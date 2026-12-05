export const BOARD_SIZE = 8;
export const SIDES = Object.freeze({ WHITE: 'white', BLACK: 'black' });
const DIAGONALS = [[-1, -1], [-1, 1], [1, -1], [1, 1]];

export function inBounds(row, col) {
  return row >= 0 && row < BOARD_SIZE && col >= 0 && col < BOARD_SIZE;
}

export function isDarkSquare(row, col) {
  return (row + col) % 2 === 1;
}

export function cloneBoard(board) {
  return board.map((row) => row.map((piece) => piece ? { ...piece } : null));
}

export function makeInitialBoard() {
  const board = Array.from({ length: BOARD_SIZE }, () => Array(BOARD_SIZE).fill(null));
  for (let row = 0; row < 3; row += 1) {
    for (let col = 0; col < BOARD_SIZE; col += 1) {
      if (isDarkSquare(row, col)) board[row][col] = { side: SIDES.BLACK, king: false };
    }
  }
  for (let row = 5; row < BOARD_SIZE; row += 1) {
    for (let col = 0; col < BOARD_SIZE; col += 1) {
      if (isDarkSquare(row, col)) board[row][col] = { side: SIDES.WHITE, king: false };
    }
  }
  return board;
}

function posKey(row, col) {
  return `${row},${col}`;
}

function promotionRow(side) {
  return side === SIDES.WHITE ? 0 : BOARD_SIZE - 1;
}

function createStep(board, from, to, captured = null) {
  const piece = board[from.row][from.col];
  return {
    from: { row: from.row, col: from.col },
    to: { row: to.row, col: to.col },
    captured: captured ? { row: captured.row, col: captured.col } : null,
    promotes: Boolean(piece && !piece.king && to.row === promotionRow(piece.side)),
  };
}

export function getCaptureSteps(board, row, col, capturedKeys = new Set()) {
  const piece = board[row]?.[col];
  if (!piece) return [];
  const from = { row, col };
  const result = [];

  if (!piece.king) {
    for (const [dr, dc] of DIAGONALS) {
      const enemyRow = row + dr;
      const enemyCol = col + dc;
      const landRow = row + 2 * dr;
      const landCol = col + 2 * dc;
      if (!inBounds(enemyRow, enemyCol) || !inBounds(landRow, landCol)) continue;
      const enemy = board[enemyRow][enemyCol];
      if (enemy && enemy.side !== piece.side && !capturedKeys.has(posKey(enemyRow, enemyCol)) && !board[landRow][landCol]) {
        result.push(createStep(board, from, { row: landRow, col: landCol }, { row: enemyRow, col: enemyCol }));
      }
    }
    return result;
  }

  for (const [dr, dc] of DIAGONALS) {
    let r = row + dr;
    let c = col + dc;
    let enemy = null;
    while (inBounds(r, c)) {
      const occupant = board[r][c];
      if (occupant) {
        // Captured pieces remain on the board until the whole capture turn ends,
        // so they still block a flying king and cannot be captured a second time.
        if (occupant.side === piece.side || capturedKeys.has(posKey(r, c)) || enemy) break;
        enemy = { row: r, col: c };
      } else if (enemy) {
        result.push(createStep(board, from, { row: r, col: c }, enemy));
      }
      r += dr;
      c += dc;
    }
  }
  return result;
}

export function getSimpleSteps(board, row, col) {
  const piece = board[row]?.[col];
  if (!piece) return [];
  const from = { row, col };
  const result = [];
  if (!piece.king) {
    const dr = piece.side === SIDES.WHITE ? -1 : 1;
    for (const dc of [-1, 1]) {
      const r = row + dr;
      const c = col + dc;
      if (inBounds(r, c) && isDarkSquare(r, c) && !board[r][c]) {
        result.push(createStep(board, from, { row: r, col: c }));
      }
    }
    return result;
  }

  for (const [dr, dc] of DIAGONALS) {
    let r = row + dr;
    let c = col + dc;
    while (inBounds(r, c) && !board[r][c]) {
      result.push(createStep(board, from, { row: r, col: c }));
      r += dr;
      c += dc;
    }
  }
  return result;
}

function applySingleStep(board, step) {
  const piece = board[step.from.row][step.from.col];
  if (!piece) throw new Error('Cannot move: source square is empty.');
  board[step.from.row][step.from.col] = null;
  if (step.promotes || step.to.row === promotionRow(piece.side)) piece.king = true;
  board[step.to.row][step.to.col] = piece;
}

function capturePathsForPiece(board, row, col) {
  const paths = [];

  function visit(position, currentBoard, captured, steps, capturedKeys) {
    const options = getCaptureSteps(currentBoard, position.row, position.col, capturedKeys);
    if (options.length === 0) {
      if (steps.length) paths.push({ steps, captures: captured, isCapture: true });
      return;
    }
    for (const step of options) {
      const nextBoard = cloneBoard(currentBoard);
      applySingleStep(nextBoard, step);
      const nextCaptured = [...captured, step.captured];
      const nextCapturedKeys = new Set(capturedKeys);
      nextCapturedKeys.add(posKey(step.captured.row, step.captured.col));
      visit(step.to, nextBoard, nextCaptured, [...steps, step], nextCapturedKeys);
    }
  }

  visit({ row, col }, board, [], [], new Set());
  return paths;
}

export function generateTurnSequences(board, side) {
  const captures = [];
  for (let row = 0; row < BOARD_SIZE; row += 1) {
    for (let col = 0; col < BOARD_SIZE; col += 1) {
      const piece = board[row][col];
      if (piece?.side === side) captures.push(...capturePathsForPiece(board, row, col));
    }
  }
  if (captures.length) return captures;

  const moves = [];
  for (let row = 0; row < BOARD_SIZE; row += 1) {
    for (let col = 0; col < BOARD_SIZE; col += 1) {
      if (board[row][col]?.side === side) {
        for (const step of getSimpleSteps(board, row, col)) {
          moves.push({ steps: [step], captures: [], isCapture: false });
        }
      }
    }
  }
  return moves;
}

export function applySequence(board, sequence) {
  const next = cloneBoard(board);
  for (const step of sequence.steps) applySingleStep(next, step);
  const seen = new Set();
  for (const captured of sequence.captures || []) {
    if (!captured) continue;
    const key = posKey(captured.row, captured.col);
    if (seen.has(key)) continue;
    seen.add(key);
    next[captured.row][captured.col] = null;
  }
  return next;
}

export function countPieces(board) {
  const result = { white: 0, black: 0, whiteKings: 0, blackKings: 0, men: 0, kings: 0 };
  for (const row of board) for (const piece of row) {
    if (!piece) continue;
    result[piece.side] += 1;
    if (piece.king) {
      result.kings += 1;
      result[`${piece.side}Kings`] += 1;
    } else {
      result.men += 1;
    }
  }
  return result;
}

export function positionKey(board, sideToMove) {
  let pieces = '';
  for (let row = 0; row < BOARD_SIZE; row += 1) {
    for (let col = 0; col < BOARD_SIZE; col += 1) {
      const piece = board[row][col];
      if (piece) pieces += `${row}${col}${piece.side === SIDES.WHITE ? 'w' : 'b'}${piece.king ? 'k' : 'm'};`;
    }
  }
  return `${sideToMove}|${pieces}`;
}

export function describeCoordinate(row, col) {
  return `${String.fromCharCode(65 + col)}${BOARD_SIZE - row}`;
}
