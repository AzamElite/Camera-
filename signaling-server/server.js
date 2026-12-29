'use strict';

const fs = require('fs');
const http = require('http');
const https = require('https');
const { WebSocketServer } = require('ws');

const PORT = Number(process.env.PORT || 8443);
const HOST = process.env.HOST || '0.0.0.0';
const MAX_FAILED_ATTEMPTS_PER_MIN = 10;

function createHttpOrHttpsServer() {
  const certPath = process.env.TLS_CERT_PATH;
  const keyPath = process.env.TLS_KEY_PATH;

  const requestHandler = (req, res) => {
    if (req.url === '/health') {
      res.writeHead(200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify({ status: 'ok', activeRooms: rooms.size }));
      return;
    }
    res.writeHead(426, { 'Content-Type': 'text/plain' });
    res.end('Upgrade Required: Connect via WebSocket (WSS).');
  };

  if (certPath && keyPath && fs.existsSync(certPath) && fs.existsSync(keyPath)) {
    return https.createServer(
      {
        cert: fs.readFileSync(certPath),
        key: fs.readFileSync(keyPath),
      },
      requestHandler
    );
  }
  return http.createServer(requestHandler);
}

/**
 * Active rooms keyed by 6-digit pairing code.
 * Room structure:
 * {
 *   code, hostId, hostName, hostSocket, hostPubKey,
 *   requireApproval, expiresAtMs,
 *   pendingViewers: Map<requestId, { socket, viewerName, deviceModel, viewerPubKey }>,
 *   approvedViewers: Map<requestId, socket>
 * }
 */
const rooms = new Map();
const socketMeta = new Map();
const rateLimits = new Map();

function isRateLimited(ip) {
  const now = Date.now();
  const entry = rateLimits.get(ip) || { count: 0, resetAt: now + 60_000 };
  if (now > entry.resetAt) {
    entry.count = 0;
    entry.resetAt = now + 60_000;
  }
  entry.count += 1;
  rateLimits.set(ip, entry);
  return entry.count > MAX_FAILED_ATTEMPTS_PER_MIN;
}

function sendJson(ws, payload) {
  if (ws && ws.readyState === 1) {
    ws.send(JSON.stringify(payload));
  }
}

function cleanupExpiredRooms() {
  const now = Date.now();
  for (const [code, room] of rooms.entries()) {
    if (room.expiresAtMs !== null && now > room.expiresAtMs && room.approvedViewers.size === 0) {
      for (const [reqId, pending] of room.pendingViewers.entries()) {
        sendJson(pending.socket, {
          type: 'pair_rejected',
          requestId: reqId,
          reason: 'Pairing code expired.',
        });
      }
      room.pendingViewers.clear();
      rooms.delete(code);
    }
  }
}

const server = createHttpOrHttpsServer();
const wss = new WebSocketServer({ server, path: '/ws' });
const sweepTimer = setInterval(cleanupExpiredRooms, 5_000);
sweepTimer.unref();

wss.on('connection', (ws, req) => {
  const remoteIp = req.headers['x-forwarded-for']?.split(',')[0]?.trim() || req.socket.remoteAddress || 'unknown';
  socketMeta.set(ws, { role: null, code: null, requestId: null, remoteIp });

  ws.on('message', (raw) => {
    let msg;
    try {
      msg = JSON.parse(raw.toString('utf8'));
    } catch {
      sendJson(ws, { type: 'error', reason: 'Malformed JSON signaling payload.' });
      return;
    }

    switch (msg.type) {
      case 'register_host':
        handleRegisterHost(ws, msg);
        break;
      case 'join_room':
        handleJoinRoom(ws, msg, remoteIp);
        break;
      case 'approve_viewer':
        handleApproveViewer(ws, msg);
        break;
      case 'reject_viewer':
        handleRejectViewer(ws, msg);
        break;
      case 'encrypted_signal':
        handleEncryptedSignal(ws, msg);
        break;
      case 'host_stopped':
        handleHostStopped(ws);
        break;
      case 'ping':
        sendJson(ws, { type: 'pong', timestampMs: msg.timestampMs || Date.now() });
        break;
      default:
        sendJson(ws, { type: 'error', reason: `Unsupported message type: ${msg.type}` });
    }
  });

  ws.on('close', () => {
    const meta = socketMeta.get(ws);
    socketMeta.delete(ws);
    if (!meta) return;

    if (meta.role === 'host' && meta.code) {
      const room = rooms.get(meta.code);
      if (room && room.hostSocket === ws) {
        teardownRoom(meta.code, 'Camera host disconnected.');
      }
    } else if (meta.role === 'viewer' && meta.code && meta.requestId) {
      const room = rooms.get(meta.code);
      if (room) {
        room.pendingViewers.delete(meta.requestId);
        const wasApproved = room.approvedViewers.delete(meta.requestId);
        if (wasApproved) {
          sendJson(room.hostSocket, {
            type: 'viewer_disconnected',
            requestId: meta.requestId,
          });
        }
      }
    }
  });
});

function handleRegisterHost(ws, msg) {
  const code = String(msg.code || '').trim();
  if (!/^\d{6}$/.test(code)) {
    sendJson(ws, { type: 'error', reason: 'Pairing code must be 6 digits.' });
    return;
  }

  // Remove any previous room owned by this host socket
  const prevMeta = socketMeta.get(ws);
  if (prevMeta?.code && prevMeta.code !== code) {
    const oldRoom = rooms.get(prevMeta.code);
    if (oldRoom && oldRoom.hostSocket === ws) {
      rooms.delete(prevMeta.code);
    }
  }

  const rawTtl = Number(msg.ttlSeconds);
  const expiresAtMs = rawTtl === 0
    ? null
    : Date.now() + Math.min(Math.max(rawTtl || 180, 30), 600) * 1000;

  rooms.set(code, {
    code,
    hostId: String(msg.hostId || ''),
    hostName: String(msg.hostName || 'Elite Camera Host'),
    hostSocket: ws,
    hostPubKey: String(msg.hostPubKey || ''),
    requireApproval: msg.requireApproval !== false,
    expiresAtMs,
    pendingViewers: new Map(),
    approvedViewers: new Map(),
  });

  socketMeta.set(ws, {
    ...socketMeta.get(ws),
    role: 'host',
    code,
  });

  sendJson(ws, {
    type: 'host_registered',
    code,
    expiresAtMs: expiresAtMs ?? 0,
  });
}

function handleJoinRoom(ws, msg, remoteIp) {
  const code = String(msg.code || '').trim();
  const requestId = String(msg.requestId || '');
  const room = rooms.get(code);

  if (!room || (room.expiresAtMs !== null && Date.now() > room.expiresAtMs)) {
    if (isRateLimited(remoteIp)) {
      sendJson(ws, { type: 'pair_rejected', requestId, reason: 'Too many invalid attempts. Wait 60s.' });
      ws.close(1008, 'Rate limit');
      return;
    }
    sendJson(ws, { type: 'pair_rejected', requestId, reason: 'Invalid or expired pairing code.' });
    return;
  }

  if (!requestId || !msg.viewerPubKey) {
    sendJson(ws, { type: 'pair_rejected', requestId, reason: 'Missing viewer identity or ECDH public key.' });
    return;
  }

  socketMeta.set(ws, {
    ...socketMeta.get(ws),
    role: 'viewer',
    code,
    requestId,
  });

  room.pendingViewers.set(requestId, {
    socket: ws,
    viewerName: String(msg.viewerName || 'Remote Viewer'),
    deviceModel: String(msg.deviceModel || 'Android'),
    viewerPubKey: String(msg.viewerPubKey),
  });

  sendJson(room.hostSocket, {
    type: 'incoming_pair_request',
    requestId,
    viewerName: String(msg.viewerName || 'Remote Viewer'),
    deviceModel: String(msg.deviceModel || 'Android'),
    viewerPubKey: String(msg.viewerPubKey),
  });
}

function handleApproveViewer(ws, msg) {
  const meta = socketMeta.get(ws);
  if (!meta || meta.role !== 'host' || !meta.code) return;
  const room = rooms.get(meta.code);
  if (!room || room.hostSocket !== ws) return;

  if (room.expiresAtMs !== null && Date.now() > room.expiresAtMs) {
    sendJson(ws, { type: 'error', reason: 'Pairing code expired before approval.' });
    return;
  }

  const pending = room.pendingViewers.get(msg.requestId);
  if (!pending) return;

  room.pendingViewers.delete(msg.requestId);
  room.approvedViewers.set(msg.requestId, pending.socket);

  sendJson(pending.socket, {
    type: 'pair_approved',
    requestId: msg.requestId,
    hostName: room.hostName,
    hostPubKey: String(msg.hostPubKey || room.hostPubKey),
  });
}

function handleRejectViewer(ws, msg) {
  const meta = socketMeta.get(ws);
  if (!meta || meta.role !== 'host' || !meta.code) return;
  const room = rooms.get(meta.code);
  if (!room || room.hostSocket !== ws) return;

  const pending = room.pendingViewers.get(msg.requestId);
  if (!pending) return;
  room.pendingViewers.delete(msg.requestId);

  sendJson(pending.socket, {
    type: 'pair_rejected',
    requestId: msg.requestId,
    reason: String(msg.reason || 'Host declined request.'),
  });
}

function handleEncryptedSignal(ws, msg) {
  const meta = socketMeta.get(ws);
  if (!meta || !meta.code) return;
  const room = rooms.get(meta.code);
  if (!room) return;

  const relayEnvelope = {
    type: 'encrypted_signal',
    requestId: msg.requestId,
    iv: msg.iv,
    ciphertext: msg.ciphertext,
  };

  if (meta.role === 'host') {
    const viewerWs = room.approvedViewers.get(msg.requestId);
    if (viewerWs) {
      sendJson(viewerWs, relayEnvelope);
    }
  } else if (meta.role === 'viewer') {
    // Only forward signaling from viewers explicitly approved by the host
    if (room.approvedViewers.get(meta.requestId) === ws) {
      sendJson(room.hostSocket, relayEnvelope);
    } else {
      sendJson(ws, { type: 'error', reason: 'Viewer not approved by host.' });
    }
  }
}

function handleHostStopped(ws) {
  const meta = socketMeta.get(ws);
  if (meta?.role === 'host' && meta.code) {
    teardownRoom(meta.code, 'Camera host stopped streaming.');
  }
}

function teardownRoom(code, reason) {
  const room = rooms.get(code);
  if (!room) return;
  rooms.delete(code);

  for (const [, pending] of room.pendingViewers.entries()) {
    sendJson(pending.socket, { type: 'host_stopped', reason });
  }
  for (const [, viewerWs] of room.approvedViewers.entries()) {
    sendJson(viewerWs, { type: 'host_stopped', reason });
  }
  room.pendingViewers.clear();
  room.approvedViewers.clear();
}

if (require.main === module) {
  server.listen(PORT, HOST, () => {
    const proto = process.env.TLS_CERT_PATH ? 'wss' : 'ws';
    console.log(`Elite Camera signaling server listening on ${proto}://${HOST}:${PORT}/ws`);
  });
}

module.exports = { server, wss, rooms };
