const { WebSocketServer } = require('ws');

const PORT = process.env.PORT || 8080;
const wss = new WebSocketServer({ port: PORT });
const rooms = new Map();

function generateRoomId() {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let code = '';
  for (let i = 0; i < 6; i++) code += chars[Math.floor(Math.random() * chars.length)];
  return rooms.has(code) ? generateRoomId() : code;
}

function sendJson(ws, data) {
  if (ws && ws.readyState === 1) ws.send(JSON.stringify(data));
}

wss.on('connection', (ws) => {
  ws.roomId = null;

  ws.on('message', (raw) => {
    let msg;
    try { msg = JSON.parse(raw.toString()); } catch (_) { return; }

    if (msg.type === 'create_room') {
      const roomId = generateRoomId();
      rooms.set(roomId, { white: ws, black: null, timeConfig: msg.timeConfig || null });
      ws.roomId = roomId;
      sendJson(ws, { type: 'room_created', roomId, color: 'w' });
      return;
    }

    if (msg.type === 'join_room') {
      const roomId = (msg.roomId || '').trim().toUpperCase();
      const room = rooms.get(roomId);
      if (!room) return sendJson(ws, { type: 'error', message: 'Bunday xona topilmadi.' });
      if (room.black) return sendJson(ws, { type: 'error', message: 'Bu xona to\'lgan.' });
      room.black = ws;
      ws.roomId = roomId;
      sendJson(room.white, { type: 'game_start', roomId, color: 'w', timeConfig: room.timeConfig });
      sendJson(room.black, { type: 'game_start', roomId, color: 'b', timeConfig: room.timeConfig });
      return;
    }

    const room = ws.roomId ? rooms.get(ws.roomId) : null;
    if (!room) return;
    const opponent = room.white === ws ? room.black : room.white;

    if (msg.type === 'move') sendJson(opponent, { type: 'opponent_move', move: msg.move });
    else if (msg.type === 'resign') sendJson(opponent, { type: 'opponent_resigned' });
    else if (msg.type === 'voice_chunk') sendJson(opponent, { type: 'voice_chunk', data: msg.data });
  });

  ws.on('close', () => {
    if (!ws.roomId) return;
    const room = rooms.get(ws.roomId);
    if (!room) return;
    const opponent = room.white === ws ? room.black : room.white;
    if (opponent) sendJson(opponent, { type: 'opponent_disconnected' });
    rooms.delete(ws.roomId);
  });
});

console.log(`Shaxmat serveri ${PORT}-portda ishlamoqda...`);
