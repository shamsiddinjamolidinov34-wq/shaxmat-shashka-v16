import { SIDES, countPieces, generateTurnSequences, applySequence, positionKey } from './rules.js';

const otherSide = (side) => (side === SIDES.WHITE ? SIDES.BLACK : SIDES.WHITE);

const TT_EXACT = 0;
const TT_LOWER = 1;
const TT_UPPER = 2;

function sequenceKey(seq) {
  const first = seq.steps[0];
  const last = seq.steps[seq.steps.length - 1];
  return `${first.from.row},${first.from.col}->${last.to.row},${last.to.col}:${seq.captures.length}`;
}

function evaluate(board, perspective) {
  const counts = countPieces(board);
  const own = perspective === SIDES.WHITE ? counts.white : counts.black;
  const enemy = perspective === SIDES.WHITE ? counts.black : counts.white;
  if (own === 0) return -100000;
  if (enemy === 0) return 100000;

  const totalPieces = counts.white + counts.black;
  const isEndgame = totalPieces <= 8;
  let score = 0;

  for (let row = 0; row < 8; row += 1) {
    for (let col = 0; col < 8; col += 1) {
      const piece = board[row][col];
      if (!piece) continue;

      const sign = piece.side === perspective ? 1 : -1;
      let value = piece.king ? 375 : 100;

      if (!piece.king) {
        const adv = piece.side === SIDES.WHITE ? 7 - row : row;
        value += adv * 6;
        if (adv === 6) value += 34; // One step from becoming a king

        // Center control (c3-f6 box)
        if (row >= 2 && row <= 5 && col >= 2 && col <= 5) {
          value += 14;
        }
        // Edge penalty for unsupported side-rim men
        if (col === 0 || col === 7) {
          value -= 7;
        }
        // Back-rank defense in opening/middlegame
        if (!isEndgame) {
          if (piece.side === SIDES.WHITE && row === 7) value += 16;
          if (piece.side === SIDES.BLACK && row === 0) value += 16;
        }
        // Triangle / diagonal support behind the piece
        const backR = piece.side === SIDES.WHITE ? row + 1 : row - 1;
        if (backR >= 0 && backR < 8) {
          if (col > 0 && board[backR][col - 1]?.side === piece.side) value += 8;
          if (col < 7 && board[backR][col + 1]?.side === piece.side) value += 8;
        }
      } else {
        // King evaluation: main diagonal (row + col === 7) & central activity
        if (row + col === 7) value += 22;
        const centerDist = Math.abs(3.5 - row) + Math.abs(3.5 - col);
        value += Math.round((7 - centerDist) * 4);
      }

      score += sign * value;
    }
  }

  // Mobility bonus in middlegame/endgame
  const ownMob = generateTurnSequences(board, perspective).length;
  const enemyMob = generateTurnSequences(board, otherSide(perspective)).length;
  if (ownMob === 0) return -99000;
  if (enemyMob === 0) return 99000;
  score += (ownMob - enemyMob) * (isEndgame ? 5 : 3);

  return score;
}

function orderMoves(sequences, ttBestKey, killerKey) {
  return sequences.slice().sort((a, b) => {
    const ka = sequenceKey(a);
    const kb = sequenceKey(b);
    if (ka === ttBestKey) return -1;
    if (kb === ttBestKey) return 1;

    let sa = a.captures.length * 1000;
    let sb = b.captures.length * 1000;
    for (const s of a.steps) {
      if (s.promotes) sa += 400;
      if (s.to.col >= 2 && s.to.col <= 5 && s.to.row >= 2 && s.to.row <= 5) sa += 20;
    }
    for (const s of b.steps) {
      if (s.promotes) sb += 400;
      if (s.to.col >= 2 && s.to.col <= 5 && s.to.row >= 2 && s.to.row <= 5) sb += 20;
    }
    if (ka === killerKey) sa += 250;
    if (kb === killerKey) sb += 250;
    return sb - sa;
  });
}

function alphaBeta(board, sideToMove, depth, alphaIn, betaIn, perspective, ply, deadline, table, killers) {
  if (Date.now() > deadline) {
    return { score: evaluate(board, perspective), timedOut: true };
  }

  const key = positionKey(board, sideToMove);
  const entry = table.get(key);
  let alpha = alphaIn;
  let beta = betaIn;

  if (entry && entry.depth >= depth) {
    if (entry.flag === TT_EXACT) return { score: entry.score, timedOut: false };
    if (entry.flag === TT_LOWER) alpha = Math.max(alpha, entry.score);
    else if (entry.flag === TT_UPPER) beta = Math.min(beta, entry.score);
    if (alpha >= beta) return { score: entry.score, timedOut: false };
  }

  const legal = generateTurnSequences(board, sideToMove);
  if (!legal.length) {
    return {
      score: sideToMove === perspective ? -100000 + ply : 100000 - ply,
      timedOut: false,
    };
  }

  // Capture extension: never stop at horizon if forced captures are on the board
  const hasCapture = legal[0].captures.length > 0;
  if (depth <= 0 && (!hasCapture || ply >= 14)) {
    return { score: evaluate(board, perspective), timedOut: false };
  }

  const nextDepth = depth <= 0 ? 0 : depth - 1;
  const maximizing = sideToMove === perspective;
  const ordered = orderMoves(legal, entry?.bestKey || null, killers[ply] || null);

  let bestScore = maximizing ? -Infinity : Infinity;
  let bestKey = null;
  let flag = maximizing ? TT_UPPER : TT_LOWER;

  for (const seq of ordered) {
    const next = applySequence(board, seq);
    const res = alphaBeta(next, otherSide(sideToMove), nextDepth, alpha, beta, perspective, ply + 1, deadline, table, killers);
    if (res.timedOut) return { score: bestScore, timedOut: true };

    if (maximizing) {
      if (res.score > bestScore) {
        bestScore = res.score;
        bestKey = sequenceKey(seq);
      }
      if (bestScore > alpha) {
        alpha = bestScore;
        flag = TT_EXACT;
      }
    } else {
      if (res.score < bestScore) {
        bestScore = res.score;
        bestKey = sequenceKey(seq);
      }
      if (bestScore < beta) {
        beta = bestScore;
        flag = TT_EXACT;
      }
    }

    if (beta <= alpha) {
      flag = maximizing ? TT_LOWER : TT_UPPER;
      if (seq.captures.length === 0) killers[ply] = sequenceKey(seq);
      break;
    }
  }

  if (table.size > 50000) table.clear();
  table.set(key, { depth, score: bestScore, flag, bestKey });
  return { score: bestScore, timedOut: false };
}

export function chooseOpponentMove(board, side = SIDES.BLACK, maxDepth = 10) {
  const legal = generateTurnSequences(board, side);
  if (!legal.length) return null;
  if (legal.length === 1) return legal[0];

  const deadline = Date.now() + 2100;
  const table = new Map();
  const killers = {};
  let bestMove = legal[0];
  let bestKey = null;

  for (let depth = 1; depth <= maxDepth; depth += 1) {
    let currentBest = null;
    let currentBestScore = -Infinity;
    let timedOut = false;

    const ordered = orderMoves(legal, bestKey, null);
    for (const seq of ordered) {
      const next = applySequence(board, seq);
      const res = alphaBeta(next, otherSide(side), depth - 1, -Infinity, Infinity, side, 1, deadline, table, killers);
      if (res.timedOut) {
        timedOut = true;
        break;
      }
      if (res.score > currentBestScore) {
        currentBestScore = res.score;
        currentBest = seq;
      }
    }

    if (!timedOut && currentBest) {
      bestMove = currentBest;
      bestKey = sequenceKey(bestMove);
      if (currentBestScore >= 99000) break;
    } else {
      break;
    }
  }

  return bestMove;
}
