import {
  BOARD_SIZE, SIDES, cloneBoard, makeInitialBoard, generateTurnSequences,
  applySequence, countPieces, positionKey, describeCoordinate,
} from './rules.js';
import { chooseOpponentMove } from './ai.js';
import { speakKeys, speakWelcome, stopSpeech, setSpeechEnabled, isSpeechEnabled, setEffectsEnabled, playEffect } from './audio.js';
import { startHomeMusic, stopHomeMusic } from './home-music.js';

const byId = (id) => document.getElementById(id);
const views = {
  home: byId('home-view'), game: byId('game-view'), settings: byId('settings-view'), guide: byId('guide-view'),
};
const boardElement = byId('board');
const commandPanel = byId('command-controls');
const commandInstruction = byId('command-instruction');
const commandButtonsElement = byId('command-buttons');
const statusElement = byId('status-line');
const announcerElement = byId('announcer');
const turnName = byId('turn-name');
const turnDot = byId('turn-dot');
const endCard = byId('end-card');
const modeButtons = [...document.querySelectorAll('[data-mode]')];

const preferences = {
  mode: localStorage.getItem('checkers-mode') || 'local',
  color: localStorage.getItem('shashka-color') || 'white',
  speech: localStorage.getItem('checkers-speech') !== 'false',
  music: localStorage.getItem('checkers-music') === 'true',
  effects: localStorage.getItem('checkers-effects') !== 'false',
};
setSpeechEnabled(preferences.speech);
setEffectsEnabled(preferences.effects);

let game = null;
let homeVisible = true;
let welcomePending = true;
let welcomeInProgress = false;
let aiThinking = false;
let clockSoundEnabled = true;
let shashkaTimerId = null;
let shashkaOnlineConnected = false;
let guideReturnView = 'home';
let pieceAnnouncementId = 0;
const TUTORIAL_START_LIMIT = 20;
const TUTORIAL_STARTS_KEY = 'checkers-tutorial-start-count';

const words = {
  '1': 'birinchi', '2': 'ikkinchi', '3': 'uchinchi', '4': 'to‘rtinchi',
  '5': 'beshinchi', '6': 'oltinchi', '7': 'yettinchi', '8': 'sakkizinchi',
};

function coordinate(row, col) {
  return describeCoordinate(row, col);
}
function voiceSquare(row, col, suffix = '') {
  return `${suffix}${coordinate(row, col)}`;
}
function squareSpeechText(row, col) {
  return `${String.fromCharCode(65 + col)} ${words[String(BOARD_SIZE - row)]} katak`;
}
let nativeSpeechSequence = 0;
function speakWithDeviceTts(text, onDone) {
  if (!isSpeechEnabled()) return false;
  const bridge = window.ShashkaSpeech;
  if (!bridge || typeof bridge.speak !== 'function') return false;
  const utteranceId = `square-${Date.now()}-${++nativeSpeechSequence}`;
  let doneListener;
  let canceledListener;
  if (onDone) {
    const cleanup = () => {
      window.removeEventListener('shashka-tts-done', doneListener);
      window.removeEventListener('shashka-tts-canceled', canceledListener);
    };
    doneListener = (event) => {
      if (event.detail !== utteranceId) return;
      cleanup();
      onDone();
    };
    canceledListener = (event) => {
      if (event.detail === utteranceId) cleanup();
    };
    window.addEventListener('shashka-tts-done', doneListener);
    window.addEventListener('shashka-tts-canceled', canceledListener);
  }
  try {
    if (bridge.speak(String(text), utteranceId) === true) return true;
  } catch {}
  if (doneListener) window.removeEventListener('shashka-tts-done', doneListener);
  if (canceledListener) window.removeEventListener('shashka-tts-canceled', canceledListener);
  return false;
}
function otherSide(side) {
  return side === SIDES.WHITE ? SIDES.BLACK : SIDES.WHITE;
}
function samePosition(a, b) {
  return Boolean(a && b && a.row === b.row && a.col === b.col);
}
function squareId(row, col) {
  return `${row}-${col}`;
}
function setStatus(text) {
  statusElement.textContent = text;
}

function announcePieceName(side) {
  const label = side === SIDES.WHITE ? 'Oq dona' : 'Qora dona';
  const announcementId = ++pieceAnnouncementId;
  announcerElement.textContent = '';
  window.setTimeout(() => {
    if (announcementId === pieceAnnouncementId) announcerElement.textContent = label;
  }, 60);
}

function shouldSpeakTutorial() {
  const savedCount = Number.parseInt(localStorage.getItem(TUTORIAL_STARTS_KEY) || '0', 10);
  const startCount = Number.isSafeInteger(savedCount) && savedCount > 0 ? savedCount : 0;
  if (startCount >= TUTORIAL_START_LIMIT) return false;
  localStorage.setItem(TUTORIAL_STARTS_KEY, String(startCount + 1));
  return true;
}

function showView(name) {
  for (const [key, element] of Object.entries(views)) element.classList.toggle('hidden', key !== name);
  byId('top-home').classList.toggle('hidden', name === 'home');
  homeVisible = name === 'home';
  if (homeVisible && preferences.music) startHomeMusic();
  else stopHomeMusic();
  if (name === 'settings') updateSettingsControls();
}

function drawPreviewBoard() {
  const root = byId('preview-board');
  root.replaceChildren();
  for (let row = 0; row < 8; row += 1) {
    for (let col = 0; col < 8; col += 1) {
      const cell = document.createElement('span');
      cell.className = `preview-cell ${((row + col) % 2) ? 'dark' : 'light'}`;
      if ((row < 3 || row > 4) && ((row + col) % 2)) {
        const piece = document.createElement('span');
        piece.className = `preview-piece ${row < 3 ? 'black' : 'white'}`;
        cell.append(piece);
      }
      root.append(cell);
    }
  }
}

function updateSettingsControls() {
  for (const button of modeButtons) button.setAttribute('aria-pressed', String(button.dataset.mode === preferences.mode));
  byId('speech-toggle').setAttribute('aria-pressed', String(preferences.speech));
  byId('music-toggle').setAttribute('aria-pressed', String(preferences.music));
  byId('effects-toggle').setAttribute('aria-pressed', String(preferences.effects));
}

function isHumanTurn() {
  return Boolean(game && (game.mode === 'two' || game.sideToMove === game.humanSide));
}


function readShashkaTimeConfig() {
  const clockEnabled = byId('shashka-clock-enabled')?.checked !== false;
  const m = Math.max(0, Number.parseInt(byId('shashka-init-min')?.value || '10', 10) || 0);
  const s = Math.max(0, Math.min(59, Number.parseInt(byId('shashka-init-sec')?.value || '0', 10) || 0));
  const initialSeconds = Math.max(10, m * 60 + s);
  const incrementEnabled = Boolean(byId('shashka-inc-enabled')?.checked);
  const incVal = Math.max(0, Number.parseInt(byId('shashka-inc-val')?.value || '0', 10) || 0);
  const incUnit = byId('shashka-inc-unit')?.value || 'sec';
  const incrementSeconds = incrementEnabled ? (incUnit === 'min' ? incVal * 60 : incVal) : 0;
  const incrementStartMove = Math.max(1, Number.parseInt(byId('shashka-inc-start')?.value || '1', 10) || 1);
  return { clockEnabled, initialSeconds, incrementEnabled: incrementEnabled && incrementSeconds > 0, incrementSeconds, incrementStartMove };
}

function formatShashkaTime(sec) {
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
}

function updateShashkaClocksUI() {
  const wEl = byId('shashka-white-clock');
  const bEl = byId('shashka-black-clock');
  if (!wEl || !bEl || !game) return;
  if (!game.clockEnabled) {
    wEl.textContent = '⬜ Oq: ∞';
    bEl.textContent = '⬛ Qora: ∞';
    return;
  }
  wEl.textContent = `⬜ Oq: ${formatShashkaTime(game.whiteTime)}`;
  bEl.textContent = `⬛ Qora: ${formatShashkaTime(game.blackTime)}`;
  wEl.style.borderColor = game.sideToMove === SIDES.WHITE && !game.over ? '#38bdf8' : '#2b5a57';
  bEl.style.borderColor = game.sideToMove === SIDES.BLACK && !game.over ? '#38bdf8' : '#2b5a57';
}

function stopShashkaTimer() {
  if (shashkaTimerId) {
    clearInterval(shashkaTimerId);
    shashkaTimerId = null;
  }
}

function startShashkaTimer() {
  stopShashkaTimer();
  if (!game || !game.clockEnabled || game.over) return;
  shashkaTimerId = setInterval(() => {
    if (!game || game.over || !game.clockEnabled) {
      stopShashkaTimer();
      return;
    }
    if (game.sideToMove === SIDES.WHITE) {
      game.whiteTime = Math.max(0, game.whiteTime - 1);
      if (clockSoundEnabled && (game.mode === 'two' || game.humanSide === SIDES.WHITE) && game.whiteTime > 0) {
        window.AndroidShashka?.playClockTick?.();
      }
      if (game.whiteTime === 0) {
        finishGame({ type: 'win', winner: SIDES.BLACK });
        return;
      }
    } else {
      game.blackTime = Math.max(0, game.blackTime - 1);
      if (clockSoundEnabled && (game.mode === 'two' || game.humanSide === SIDES.BLACK) && game.blackTime > 0) {
        window.AndroidShashka?.playClockTick?.();
      }
      if (game.blackTime === 0) {
        finishGame({ type: 'win', winner: SIDES.WHITE });
        return;
      }
    }
    updateShashkaClocksUI();
  }, 1000);
}

function startGame(onlineSide = null, onlineTimeConfig = null) {
  const tutorialIsDue = shouldSpeakTutorial();
  stopHomeMusic();
  stopSpeech();
  speakKeys('game-started');
  aiThinking = false;
  const activeMode = onlineSide ? 'online' : preferences.mode;
  const tc = onlineTimeConfig || readShashkaTimeConfig();
  const chosenColor = preferences.color === 'random'
    ? (Math.random() < 0.5 ? SIDES.WHITE : SIDES.BLACK)
    : (preferences.color === 'black' ? SIDES.BLACK : SIDES.WHITE);
  const humanSide = activeMode === 'online'
    ? onlineSide
    : (activeMode === 'local' ? chosenColor : null);
  const board = makeInitialBoard();
  game = {
    board,
    mode: activeMode,
    humanSide,
    clockEnabled: tc.clockEnabled,
    whiteTime: tc.initialSeconds,
    blackTime: tc.initialSeconds,
    incrementEnabled: tc.incrementEnabled,
    incrementSeconds: tc.incrementSeconds,
    incrementStartMove: tc.incrementStartMove,
    whiteMovesCount: 0,
    blackMovesCount: 0,
    turnSteps: [],
    isRemoteTurn: false,
    sideToMove: SIDES.WHITE,
    selected: null,
    selectedPaths: [],
    turnPaths: generateTurnSequences(board, SIDES.WHITE),
    pendingCaptures: [],
    turnStartWasMan: null,
    lastMove: null,
    chainInProgress: false,
    over: false,
    quietHalfmoves: 0,
    repeatedPositions: new Map(),
    royalSignature: null,
    royalHalfmoves: 0,
  };
  game.repeatedPositions.set(positionKey(game.board, game.sideToMove), 1);
  byId('end-card').classList.add('hidden');
  byId('board').classList.remove('hidden');
  byId('game-title').textContent = 'O‘yin maydoni';
  showView('game');
  updateTurnDisplay();
  updateShashkaClocksUI();
  const micBtn = byId('shashka-mic-btn');
  if (micBtn) micBtn.disabled = activeMode !== 'online';
  startShashkaTimer();
  renderBoard();
  if (game.mode === 'online') {
    if (game.humanSide === SIDES.WHITE) {
      setStatus('Onlayn o‘yin boshlandi. Siz oq donasiz. Donani tanlang.');
      speakKeys('you-white', 'your-turn');
    } else {
      setStatus('Onlayn o‘yin boshlandi. Siz qora donasiz. Raqib yurishini kuting.');
      speakKeys('you-black', 'opponent-turn');
    }
  } else if (game.mode === 'local' && game.humanSide === SIDES.WHITE) {
    const msg = 'Siz oq donalarda o‘ynayapsiz. Rangni o‘zgartirish uchun sozlamalar menyusiga kiring. Oqlar birinchi yuradi, donani tanlang.';
    setStatus(msg);
    window.AndroidShashka?.speakText?.(msg);
  } else if (game.mode === 'local') {
    const msg = 'Siz qora donalarda o‘ynayapsiz. Rangni o‘zgartirish uchun sozlamalar menyusiga kiring. Avval oq donalarda kompyuter yuradi.';
    setStatus(msg);
    window.AndroidShashka?.speakText?.(msg);
    scheduleOpponentMove();
  } else {
    setStatus('Oq yuradi. Donani tanlang.');
    speakKeys('white-turn');
  }
  if (tutorialIsDue) speakKeys('tutorial-controls');
}

function updateTurnDisplay() {
  if (!game) return;
  turnDot.classList.toggle('black', game.sideToMove === SIDES.BLACK);
  if ((game?.mode || preferences.mode) === 'local') {
    const sideName = game.sideToMove === SIDES.WHITE ? 'oq' : 'qora';
    turnName.textContent = game.sideToMove === game.humanSide ? `Siz (${sideName})` : `Raqibingiz (${sideName})`;
  } else {
    turnName.textContent = game.sideToMove === SIDES.WHITE ? 'Oq yuradi' : 'Qora yuradi';
  }
}

function pendingCaptureAt(row, col) {
  return game.pendingCaptures.some((piece) => piece.row === row && piece.col === col);
}

function renderBoard({ focusCommands = false } = {}) {
  if (!game) return;
  const legalTargets = new Map();
  if (game.selected) {
    for (const sequence of game.selectedPaths) {
      const next = sequence.steps[0]?.to;
      if (next) legalTargets.set(squareId(next.row, next.col), Boolean(sequence.steps[0].captured));
    }
  }
  const fragment = document.createDocumentFragment();
  for (let row = 0; row < BOARD_SIZE; row += 1) {
    for (let col = 0; col < BOARD_SIZE; col += 1) {
      const isDark = ((row + col) % 2) === 1;
      const square = document.createElement('button');
      square.type = 'button';
      square.className = `square ${isDark ? 'dark' : 'light'}`;
      square.setAttribute('role', 'gridcell');
      square.dataset.row = String(row);
      square.dataset.col = String(col);
      const piece = game.board[row][col];
      const selected = samePosition(game.selected, { row, col });
      const target = legalTargets.get(squareId(row, col));
      if (selected) square.classList.add('selected');
      if (target !== undefined) square.classList.add(target ? 'capture-destination' : 'destination');
      if (game.lastMove && (samePosition(game.lastMove.from, { row, col }) || samePosition(game.lastMove.to, { row, col }))) square.classList.add('last-move');
      if (piece && pendingCaptureAt(row, col)) square.classList.add('pending-capture');

      const sqLabel = `${String.fromCharCode(65 + col)}${BOARD_SIZE - row}`;
      const spokenSq = `${String.fromCharCode(65 + col)} ${BOARD_SIZE - row}`;
      let ariaDesc = `${spokenSq}, `;
      if (!piece) {
        ariaDesc += isDark ? "bo'sh qora katak" : "bo'sh oq katak";
      } else {
        ariaDesc += piece.side === SIDES.WHITE ? 'oq ' : 'qora ';
        ariaDesc += piece.king ? 'damka' : 'oddiy dona';
      }
      if (selected) ariaDesc += ', tanlangan';
      if (target !== undefined) ariaDesc += target ? ', urish mumkin' : ', yurish mumkin';
      square.setAttribute('aria-label', ariaDesc);

      if (piece) {
        const checker = document.createElement('span');
        checker.className = `checker ${piece.side === SIDES.WHITE ? 'white' : 'black'}${piece.king ? ' king' : ''}`;
        checker.setAttribute('aria-hidden', 'true');
        square.append(checker);
      }
      if (isDark) {
        const coordBadge = document.createElement('span');
        coordBadge.className = 'rank-label';
        coordBadge.textContent = sqLabel;
        coordBadge.setAttribute('aria-hidden', 'true');
        square.append(coordBadge);
      }
      square.addEventListener('click', onSquareClick);
      fragment.append(square);
    }
  }
  boardElement.replaceChildren(fragment);
  renderCommandControls(focusCommands);
}

function renderCommandControls(focusFirst = false) {
  if (!game) {
    commandPanel.classList.add('hidden');
    commandButtonsElement.replaceChildren();
    return;
  }
  commandPanel.classList.remove('hidden');
  const fragment = document.createDocumentFragment();

  if (game.over) {
    commandInstruction.textContent = 'O‘yin tugadi.';
  } else if (aiThinking || !isHumanTurn()) {
    commandInstruction.textContent = 'Raqib yurmoqda. Navbatingiz kelguncha kuting.';
  } else if (game.selected) {
    commandInstruction.textContent = game.chainInProgress
      ? 'Urish zanjiri davom etadi. Keyingi urish buyrug‘ini tanlang.'
      : 'Endi boriladigan katak uchun yurish buyrug‘ini tanlang.';
    const destinations = new Map();
    for (const sequence of game.selectedPaths) {
      const step = sequence.steps[0];
      if (!step?.to) continue;
      const key = squareId(step.to.row, step.to.col);
      const old = destinations.get(key);
      destinations.set(key, {
        row: step.to.row,
        col: step.to.col,
        capture: Boolean(step.captured || old?.capture),
      });
    }
    for (const destination of destinations.values()) {
      const button = document.createElement('button');
      const action = destination.capture ? 'Urish' : 'Yurish';
      const squareName = squareSpeechText(destination.row, destination.col).replace(/ katak$/, ' katakka');
      button.type = 'button';
      button.className = 'command-button';
      button.textContent = `${action}: ${squareName}`;
      button.setAttribute('aria-label', `${action}, ${squareName}.`);
      button.addEventListener('click', () => handleSquareClick(destination.row, destination.col, true));
      fragment.append(button);
    }
  } else {
    commandInstruction.textContent = 'Yurishi mumkin bo‘lgan donangizni buyruq tugmalaridan tanlang.';
    const sources = new Map();
    for (const sequence of game.turnPaths) {
      const from = sequence.steps[0]?.from;
      if (from) sources.set(squareId(from.row, from.col), from);
    }
    for (const from of sources.values()) {
      const piece = game.board[from.row][from.col];
      if (!piece) continue;
      const pieceName = `${piece.side === SIDES.WHITE ? 'Oq' : 'Qora'} ${piece.king ? 'damka' : 'dona'}`;
      const squareName = squareSpeechText(from.row, from.col);
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'command-button';
      button.textContent = `${pieceName}: ${squareName}ni tanlash`;
      button.setAttribute('aria-label', `${pieceName}, ${squareName}. Donani tanlash buyrug‘i.`);
      button.addEventListener('click', () => selectPiece(from.row, from.col, true));
      fragment.append(button);
    }
    if (!sources.size) commandInstruction.textContent = 'Hozir yurishi mumkin bo‘lgan dona yo‘q.';
  }

  commandButtonsElement.replaceChildren(fragment);
  if (focusFirst) (commandButtonsElement.querySelector('button') || commandInstruction).focus({ preventScroll: true });
}

function selectPiece(row, col, fromCommand = false) {
  const piece = game.board[row][col];
  if (!piece || piece.side !== game.sideToMove) {
    const prompt = `${squareSpeechText(row, col)}. O‘z navbatingizdagi donani tanlang.`;
    if (!speakWithDeviceTts(prompt)) {
      speakKeys('invalid-piece', voiceSquare(row, col, 'cell_'));
    }
    setStatus(prompt);
    return;
  }
  const paths = game.turnPaths.filter((sequence) => samePosition(sequence.steps[0]?.from, { row, col }));
  if (!paths.length) {
    const hasForcedCapture = game.turnPaths.some((sequence) => sequence.isCapture);
    const prompt = hasForcedCapture
      ? `${squareSpeechText(row, col)}. Urish majburiy. Urishi mumkin bo‘lgan boshqa donani tanlang.`
      : `${squareSpeechText(row, col)}. Bu dona hozir yura olmaydi. Boshqa donani tanlang.`;
    if (!speakWithDeviceTts(prompt)) {
      speakKeys(hasForcedCapture ? 'forced-capture' : 'invalid-piece', voiceSquare(row, col, 'cell_'));
    }
    if (hasForcedCapture) {
      setStatus(prompt);
    } else {
      setStatus(prompt);
    }
    return;
  }
  game.selected = { row, col };
  game.selectedPaths = paths;
  const colour = piece.side === SIDES.WHITE ? 'white-selected' : 'black-selected';
  const pieceVoice = piece.side === SIDES.WHITE ? 'checker-white' : 'checker-black';
  const pieceName = piece.side === SIDES.WHITE ? 'Oq dona' : 'Qora dona';
  const squareName = squareSpeechText(row, col);
  if (fromCommand) {
    setStatus(`${pieceName}, ${squareName} tanlandi. Endi yurish buyrug‘ini tanlang.`);
  } else {
    if (!speakWithDeviceTts(`${pieceName}. ${squareName} tanlandi. Ajratilgan katakka bir marta bosing.`)) {
      speakKeys(pieceVoice, colour, voiceSquare(row, col, 'cell_'));
    }
    setStatus(`${pieceName}, ${squareName} tanlandi. Ajratilgan katakka bir marta bosing.`);
  }
  renderBoard({ focusCommands: fromCommand });
}

function onSquareClick(event) {
  const row = Number(event.currentTarget.dataset.row);
  const col = Number(event.currentTarget.dataset.col);
  handleSquareClick(row, col);
}

function handleSquareClick(row, col, fromCommand = false) {
  if (!game || game.over || aiThinking || !isHumanTurn()) return;
  const piece = game.board[row][col];
  const target = { row, col };

  if (game.chainInProgress) {
    if (samePosition(game.selected, target)) {
      speakKeys('continue-capture');
      setStatus('Urishni davom ettirish uchun ajratilgan kataklardan birini tanlang.');
      return;
    }
    const matches = game.selectedPaths.filter((sequence) => samePosition(sequence.steps[0]?.to, target));
    if (matches.length) commitStep(matches[0].steps[0], matches, fromCommand);
    else {
      if (!speakWithDeviceTts(`${squareSpeechText(row, col)}. Urish zanjiri tugamadi. Ko‘rsatilgan kataklardan biriga yuring.`)) {
        speakKeys('continue-capture', 'invalid-move', voiceSquare(row, col, 'cell_'));
      }
      setStatus(`${squareSpeechText(row, col)}. Urish zanjiri tugamadi. Ko‘rsatilgan kataklardan biriga yuring.`);
    }
    return;
  }

  if (game.selected) {
    const matches = game.selectedPaths.filter((sequence) => samePosition(sequence.steps[0]?.to, target));
    if (matches.length) {
      commitStep(matches[0].steps[0], matches, fromCommand);
      return;
    }
    if (piece?.side === game.sideToMove) {
      selectPiece(row, col, fromCommand);
      return;
    }
    const prompt = `${squareSpeechText(row, col)}. Bu katakka qonuniy yurish yo‘q. Ajratilgan katakni tanlang.`;
    if (!speakWithDeviceTts(prompt)) speakKeys('invalid-move', voiceSquare(row, col, 'cell_'));
    setStatus(prompt);
    return;
  }

  if (piece?.side === game.sideToMove) {
    selectPiece(row, col, fromCommand);
  } else {
    const prompt = `${squareSpeechText(row, col)}. O‘z navbatingizdagi donani tanlang.`;
    if (!speakWithDeviceTts(prompt)) speakKeys('select-piece', voiceSquare(row, col, 'cell_'));
    setStatus(prompt);
  }
}

function commitStep(step, matchingSequences, fromCommand = false) {
  if (game && !game.isRemoteTurn) game.turnSteps.push(step);
  const movingPiece = game.board[step.from.row][step.from.col];
  if (!game.turnStartWasMan && movingPiece) game.turnStartWasMan = !movingPiece.king;
  game.board = applySequence(game.board, { steps: [step], captures: [] });
  if (step.captured) game.pendingCaptures.push(step.captured);
  game.lastMove = { from: step.from, to: step.to };
  game.selected = { ...step.to };
  const remaining = matchingSequences.map((sequence) => ({
    ...sequence,
    steps: sequence.steps.slice(1),
  }));
  const canContinue = remaining.some((sequence) => sequence.steps.length > 0);
  const voiceColor = movingPiece?.side === SIDES.WHITE ? 'checker-white' : 'checker-black';
  const speech = [voiceColor, voiceSquare(step.from.row, step.from.col, 'from_'), voiceSquare(step.to.row, step.to.col, 'to_')];
  if (step.captured) speech.push('captured');
  const wasPromoted = Boolean(step.promotes || game.board[step.to.row][step.to.col]?.king && !movingPiece?.king);
  if (wasPromoted) speech.push('promoted');
  speech.push(canContinue ? 'continue-capture' : 'move-done');
  const movedColor = movingPiece?.side === SIDES.WHITE ? 'Oq' : 'Qora';
  const fromSquare = squareSpeechText(step.from.row, step.from.col);
  const toSquare = squareSpeechText(step.to.row, step.to.col);
  const destinationSquare = toSquare.replace(/ katak$/, ' katakka');
  const moveAnnouncement = [`${movedColor} dona ${fromSquare}dan ${destinationSquare} yurdi.`];
  if (step.captured) moveAnnouncement.push('Raqib donasi urildi.');
  if (wasPromoted) moveAnnouncement.push('Dona damka bo‘ldi.');
  if (canContinue) moveAnnouncement.push('Urishni davom ettiring.');
  if (!speakWithDeviceTts(moveAnnouncement.join(' '), () => playEffect('move'))) {
    speakKeys(speech).finally(() => playEffect('move'));
  }
  setStatus(`${movedColor} dona ${fromSquare}dan ${destinationSquare} yurdi${step.captured ? '. Raqib donasi urildi' : ''}${wasPromoted ? '. Dona damka bo‘ldi' : ''}.`);

  if (canContinue) {
    game.selectedPaths = remaining;
    game.chainInProgress = true;
    renderBoard({ focusCommands: fromCommand });
    return;
  }
  finishTurn(fromCommand);
  announcePieceName(movingPiece.side);
}

function royalEndgameSignature(board) {
  const counts = countPieces(board);
  if (counts.white === 3 && counts.whiteKings === 3 && counts.black === 1 && counts.blackKings === 1) return 'white-three-kings';
  if (counts.black === 3 && counts.blackKings === 3 && counts.white === 1 && counts.whiteKings === 1) return 'black-three-kings';
  return null;
}

function finishTurn(fromCommand = false) {
  if (game.clockEnabled && game.incrementEnabled && game.incrementSeconds > 0) {
    if (game.sideToMove === SIDES.WHITE) {
      game.whiteMovesCount += 1;
      if (game.whiteMovesCount >= game.incrementStartMove) game.whiteTime += game.incrementSeconds;
    } else {
      game.blackMovesCount += 1;
      if (game.blackMovesCount >= game.incrementStartMove) game.blackTime += game.incrementSeconds;
    }
    updateShashkaClocksUI();
  }
  if (game.mode === 'online' && !game.isRemoteTurn && game.turnSteps.length > 0) {
    window.AndroidShashka?.sendMove?.(JSON.stringify({ steps: game.turnSteps }));
  }
  game.turnSteps = [];
  const capturedCount = game.pendingCaptures.length;
  for (const captured of game.pendingCaptures) game.board[captured.row][captured.col] = null;
  game.pendingCaptures = [];
  game.chainInProgress = false;
  game.selected = null;
  game.selectedPaths = [];

  if (capturedCount || game.turnStartWasMan) game.quietHalfmoves = 0;
  else game.quietHalfmoves += 1;
  game.turnStartWasMan = null;

  game.sideToMove = otherSide(game.sideToMove);
  const key = positionKey(game.board, game.sideToMove);
  const repetitions = (game.repeatedPositions.get(key) || 0) + 1;
  game.repeatedPositions.set(key, repetitions);
  const signature = royalEndgameSignature(game.board);
  if (signature) {
    if (signature === game.royalSignature) game.royalHalfmoves += 1;
    else {
      game.royalSignature = signature;
      game.royalHalfmoves = 0;
    }
  } else {
    game.royalSignature = null;
    game.royalHalfmoves = 0;
  }

  const pieces = countPieces(game.board);
  const previousSide = otherSide(game.sideToMove);
  if (pieces[game.sideToMove] === 0 || generateTurnSequences(game.board, game.sideToMove).length === 0) {
    finishGame({ type: 'win', winner: previousSide }, fromCommand);
    return;
  }
  if (repetitions >= 3 || game.quietHalfmoves >= 80 || game.royalHalfmoves >= 30) {
    finishGame({ type: 'draw' }, fromCommand);
    return;
  }

  game.turnPaths = generateTurnSequences(game.board, game.sideToMove);
  updateTurnDisplay();
  renderBoard({ focusCommands: fromCommand });
  if (game.mode === 'local' || game.mode === 'online') {
    if (game.sideToMove === game.humanSide) {
      speakKeys('your-turn');
      setStatus('Sizning navbatingiz. Donani tanlang.');
    } else {
      speakKeys('opponent-turn');
      setStatus('Endi navbat raqibingizda. Iltimos, kutib turing.');
      if (game.mode === 'local') scheduleOpponentMove();
    }
  } else if (game.sideToMove === SIDES.WHITE) {
    speakKeys('white-turn');
    setStatus('Oq yuradi. Donani tanlang.');
  } else {
    speakKeys('black-turn');
    setStatus('Qora yuradi. Donani tanlang.');
  }
}

function finishGame(result, focusCommands = false) {
  stopShashkaTimer();
  game.over = true;
  aiThinking = false;
  endCard.classList.remove('hidden');
  if (result.type === 'draw') {
    byId('result-title').textContent = 'Durang';
    byId('result-description').textContent = 'Shashka qoidalariga ko‘ra o‘yin durang bilan yakunlandi.';
    setStatus('O‘yin durang bilan tugadi.');
    speakKeys('draw');
  } else {
    const winner = result.winner;
    let message;
    if ((game?.mode || preferences.mode) === 'local') {
      const playerWon = winner === game.humanSide;
      message = playerWon ? 'Siz g‘alaba qozondingiz.' : 'Raqibingiz g‘alaba qozondi.';
      byId('result-title').textContent = playerWon ? 'Siz g‘alaba qozondingiz' : 'Raqibingiz g‘alaba qozondi';
      speakKeys(playerWon ? 'win' : 'loss');
      playEffect(playerWon ? 'win' : 'loss');
    } else {
      message = winner === SIDES.WHITE ? 'Oq g‘alaba qozondi.' : 'Qora g‘alaba qozondi.';
      byId('result-title').textContent = message;
      speakKeys(winner === SIDES.WHITE ? 'white-won' : 'black-won');
      playEffect('win');
    }
    byId('result-description').textContent = message;
    setStatus(message);
  }
  updateTurnDisplay();
  renderBoard({ focusCommands });
  endCard.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

function scheduleOpponentMove() {
  if (game.mode !== 'local' || game.over || game.sideToMove !== otherSide(game.humanSide)) return;
  const scheduledGame = game;
  const opponentSide = otherSide(game.humanSide);
  aiThinking = true;
  updateTurnDisplay();
  updateShashkaClocksUI();
  const micBtn = byId('shashka-mic-btn');
  if (micBtn) micBtn.disabled = activeMode !== 'online';
  startShashkaTimer();
  renderBoard();
  window.setTimeout(async () => {
    if (!game || game !== scheduledGame || game.over || game.sideToMove !== opponentSide) return;
    setStatus('Kompyuter yurmoqda...');
    if (!game || game !== scheduledGame || game.over || game.sideToMove !== opponentSide) return;
    const selected = chooseOpponentMove(cloneBoard(game.board), opponentSide, 10);
    if (!selected) {
      finishGame({ type: 'win', winner: game.humanSide });
      return;
    }
    let alternatives = [selected];
    for (let i = 0; i < selected.steps.length; i += 1) {
      if (!game || game !== scheduledGame || game.over) return;
      const step = selected.steps[i];
      const matches = alternatives.filter((sequence) => samePosition(sequence.steps[0]?.from, step.from) && samePosition(sequence.steps[0]?.to, step.to));
      if (!matches.length) break;
      await new Promise((resolve) => window.setTimeout(resolve, 250));
      if (game !== scheduledGame) return;
      commitStep(step, matches);
      alternatives = matches.map((sequence) => ({ ...sequence, steps: sequence.steps.slice(1) }));
      if (i < selected.steps.length - 1) {
        game.chainInProgress = true;
        game.selectedPaths = alternatives;
      }
    }
    aiThinking = false;
    if (game && !game.over) renderBoard();
  }, 550);
}

function goHome() {
  stopShashkaTimer();
  stopSpeech();
  speakKeys('back');
  game = null;
  aiThinking = false;
  showView('home');
}

function openGuide(from = 'home') {
  guideReturnView = from;
  showView('guide');
  speakKeys('guide-full');
}

function setMode(mode) {
  preferences.mode = mode;
  localStorage.setItem('checkers-mode', mode);
  updateSettingsControls();
  setStatus('O‘yin turi saqlandi.');
}

function toggleSpeech() {
  if (preferences.speech) {
    speakKeys('speech-off');
    window.setTimeout(() => {
      preferences.speech = false;
      localStorage.setItem('checkers-speech', 'false');
      setSpeechEnabled(false);
      updateSettingsControls();
    }, 1400);
  } else {
    preferences.speech = true;
    localStorage.setItem('checkers-speech', 'true');
    setSpeechEnabled(true);
    updateSettingsControls();
    speakKeys('speech-on');
  }
}

function toggleMusic() {
  preferences.music = !preferences.music;
  localStorage.setItem('checkers-music', String(preferences.music));
  updateSettingsControls();
  speakKeys(preferences.music ? 'music-on' : 'music-off');
  if (!preferences.music) stopHomeMusic();
  else if (homeVisible) startHomeMusic();
}

function toggleEffects() {
  preferences.effects = !preferences.effects;
  localStorage.setItem('checkers-effects', String(preferences.effects));
  setEffectsEnabled(preferences.effects);
  updateSettingsControls();
  speakKeys('saved');
}

byId('start-game').addEventListener('click', startGame);
byId('open-settings').addEventListener('click', () => showView('settings'));
byId('top-settings').addEventListener('click', () => showView('settings'));
byId('open-guide').addEventListener('click', () => openGuide('settings'));
byId('show-guide-game').addEventListener('click', () => openGuide('game'));
byId('top-home').addEventListener('click', goHome);
byId('settings-back').addEventListener('click', goHome);
byId('guide-back').addEventListener('click', () => { stopSpeech(); speakKeys('back'); showView(guideReturnView); });
byId('exit-game').addEventListener('click', goHome);
byId('restart-game').addEventListener('click', startGame);
byId('play-again').addEventListener('click', startGame);
byId('end-home').addEventListener('click', goHome);
byId('speech-toggle').addEventListener('click', toggleSpeech);
byId('music-toggle').addEventListener('click', toggleMusic);
byId('effects-toggle').addEventListener('click', toggleEffects);
modeButtons.forEach((button) => button.addEventListener('click', () => setMode(button.dataset.mode)));

// Try the welcome line on entry; if the browser blocks autoplay, retry on the first touch.
speakWelcome().then((played) => { if (played) welcomePending = false; });
document.addEventListener('pointerdown', () => {
  if (homeVisible && preferences.music) startHomeMusic();
  if (welcomePending && !welcomeInProgress) {
    welcomeInProgress = true;
    welcomePending = false;
    speakWelcome().then((played) => { if (!played) welcomePending = true; welcomeInProgress = false; });
  }
}, { once: true });
document.addEventListener('click', (event) => {
  const button = event.target.closest('[data-voice]');
  if (button) speakKeys(button.dataset.voice);
}, true);

window.addEventListener('load', () => {
  drawPreviewBoard();
  updateSettingsControls();
  if (preferences.music) startHomeMusic();
});

if ('serviceWorker' in navigator && location.protocol !== 'file:' && location.hostname !== 'appassets.androidplatform.net') {
  window.addEventListener('load', () => navigator.serviceWorker.register('./service-worker.js').catch(() => {}));
}


byId('shashka-inc-enabled')?.addEventListener('change', (e) => {
  byId('shashka-inc-box')?.classList.toggle('hidden', !e.target.checked);
});

byId('shashka-clock-sound-btn')?.addEventListener('click', () => {
  clockSoundEnabled = !clockSoundEnabled;
  const btn = byId('shashka-clock-sound-btn');
  btn.setAttribute('aria-pressed', String(clockSoundEnabled));
  btn.textContent = clockSoundEnabled ? '⏱️ Soat ovozi: Yoniq' : '⏱️ Soat ovozi: O‘chiq';
  setStatus(clockSoundEnabled ? 'Soat ovozi yoqildi.' : 'Soat ovozi o‘chirildi.');
});

byId('shashka-mic-btn')?.addEventListener('click', () => {
  window.AndroidShashka?.toggleMic?.();
});

byId('shashka-connect-btn')?.addEventListener('click', () => {
  const url = byId('shashka-server-url')?.value?.trim() || 'wss://broker.emqx.io:8084/mqtt';
  byId('shashka-online-status').textContent = 'Ulanmoqda...';
  window.AndroidShashka?.connect?.(url);
});

byId('shashka-create-room-btn')?.addEventListener('click', () => {
  window.AndroidShashka?.createRoom?.(JSON.stringify(readShashkaTimeConfig()));
});

byId('shashka-join-room-btn')?.addEventListener('click', () => {
  const code = byId('shashka-join-code')?.value?.trim();
  if (code) window.AndroidShashka?.joinRoom?.(code);
});

window.onShashkaConnection = (connected, err) => {
  shashkaOnlineConnected = Boolean(connected);
  byId('shashka-create-room-btn').disabled = !connected;
  byId('shashka-join-room-btn').disabled = !connected;
  byId('shashka-online-status').textContent = connected ? 'Serverga ulandi!' : (`Ulanmagan${err ? ': ' + err : ''}`);
};

window.onShashkaRoomCreated = (code) => {
  byId('shashka-online-status').textContent = `Xona yaratildi: ${code}. Raqib kutilmoqda...`;
};

window.onShashkaGameStart = (side, tc) => {
  setMode('online');
  startGame(side, tc);
};

window.onShashkaOpponentMove = async (seq) => {
  if (!game || game.over || !seq?.steps?.length) return;
  game.isRemoteTurn = true;
  let alternatives = [seq];
  for (let i = 0; i < seq.steps.length; i += 1) {
    const step = seq.steps[i];
    const matches = alternatives.filter((s) => samePosition(s.steps[0]?.from, step.from) && samePosition(s.steps[0]?.to, step.to));
    if (i > 0) await new Promise((r) => setTimeout(r, 220));
    commitStep(step, matches.length ? matches : [seq], false);
    alternatives = matches.map((s) => ({ ...s, steps: s.steps.slice(1) }));
  }
  if (game) game.isRemoteTurn = false;
};

window.onShashkaOpponentResigned = () => {
  if (game && !game.over) finishGame({ type: 'win', winner: game.humanSide });
};

window.onShashkaOpponentDisconnected = () => {
  if (game && !game.over) finishGame({ type: 'win', winner: game.humanSide });
};

window.onShashkaError = (msg) => {
  byId('shashka-online-status').textContent = `Xato: ${msg}`;
};

window.onShashkaMicState = (active) => {
  const btn = byId('shashka-mic-btn');
  if (!btn) return;
  btn.setAttribute('aria-pressed', String(active));
  btn.textContent = active ? '🎤 Mikrofon: Yoqilgan' : '🎤 Mikrofon';
};


const savedShashkaTheme = localStorage.getItem('shashka-theme') || 'classic';
document.body.dataset.shashkaTheme = savedShashkaTheme;
document.querySelectorAll('[data-shashka-theme]').forEach((btn) => {
  btn.setAttribute('aria-pressed', String(btn.dataset.shashkaTheme === savedShashkaTheme));
  btn.addEventListener('click', () => {
    const t = btn.dataset.shashkaTheme;
    document.body.dataset.shashkaTheme = t;
    localStorage.setItem('shashka-theme', t);
    document.querySelectorAll('[data-shashka-theme]').forEach((b) => {
      b.setAttribute('aria-pressed', String(b.dataset.shashkaTheme === t));
    });
    setStatus('Doska rangi yangilandi.');
  });
});


function formatShashkaSpokenTime(sec) {
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  if (m > 0 && s > 0) return `${m} daqiqa ${s} soniya`;
  if (m > 0) return `${m} daqiqa`;
  return `${s} soniya`;
}

window.onShashkaVolumeDownTimeCheck = () => {
  if (!game || !game.clockEnabled) {
    window.AndroidShashka?.speakText?.('Vaqt cheklanmagan.');
    return;
  }
  const mySide = game.humanSide || SIDES.WHITE;
  const mySec = mySide === SIDES.WHITE ? game.whiteTime : game.blackTime;
  const oppSec = mySide === SIDES.WHITE ? game.blackTime : game.whiteTime;
  window.AndroidShashka?.speakText?.(`Sizning vaqtingiz: ${formatShashkaSpokenTime(mySec)}. Raqibingiz vaqti: ${formatShashkaSpokenTime(oppSec)}.`);
};

function parseAndExecuteShashkaMove(rawText) {
  if (!game || game.over || aiThinking || !isHumanTurn()) {
    window.AndroidShashka?.speakText?.('Hozir sizning navbatingiz emas.');
    return false;
  }
  const cleaned = String(rawText || '').toLowerCase().replace(/[^a-h1-8]/g, ' ').trim();
  const coords = [];
  const tokens = cleaned.split(/\s+/);
  for (const tok of tokens) {
    const m = tok.match(/^([a-h])([1-8])$/);
    if (m) {
      coords.push({ col: m[1].charCodeAt(0) - 97, row: 8 - Number.parseInt(m[2], 10) });
    } else if (tok.length === 4 && /^[a-h][1-8][a-h][1-8]$/.test(tok)) {
      coords.push({ col: tok.charCodeAt(0) - 97, row: 8 - Number.parseInt(tok[1], 10) });
      coords.push({ col: tok.charCodeAt(2) - 97, row: 8 - Number.parseInt(tok[3], 10) });
    }
  }
  if (coords.length < 2) {
    window.AndroidShashka?.speakText?.(`Yurish tushunilmadi: ${rawText}`);
    return false;
  }
  const from = coords[0];
  const to = coords[1];
  const paths = game.chainInProgress ? game.selectedPaths : game.turnPaths;
  const matching = paths.filter((seq) => {
    const s = seq.steps[0];
    return s && s.from.row === from.row && s.from.col === from.col && s.to.row === to.row && s.to.col === to.col;
  });
  if (!matching.length) {
    window.AndroidShashka?.speakText?.('Bu yurish qoidalarga to‘g‘ri kelmaydi.');
    return false;
  }
  const piece = game.board[from.row]?.[from.col];
  if (!game.chainInProgress) {
    game.selected = { row: from.row, col: from.col };
    game.turnStartWasMan = Boolean(piece && !piece.king);
  }
  commitStep(matching[0].steps[0], matching, true);
  return true;
}

byId('shashka-voice-btn')?.addEventListener('click', () => {
  window.AndroidShashka?.startVoiceMove?.();
});

byId('shashka-move-submit')?.addEventListener('click', () => {
  const input = byId('shashka-move-input');
  if (!input) return;
  if (parseAndExecuteShashkaMove(input.value)) {
    input.value = '';
  }
});

window.onShashkaVoiceInput = (spokenText) => {
  const input = byId('shashka-move-input');
  if (input) input.value = spokenText;
  parseAndExecuteShashkaMove(spokenText);
};


document.querySelectorAll('[data-shashka-color]').forEach((btn) => {
  btn.setAttribute('aria-pressed', String(btn.dataset.shashkaColor === preferences.color));
  btn.addEventListener('click', () => {
    const c = btn.dataset.shashkaColor;
    preferences.color = c;
    localStorage.setItem('shashka-color', c);
    document.querySelectorAll('[data-shashka-color]').forEach((b) => {
      b.setAttribute('aria-pressed', String(b.dataset.shashkaColor === c));
    });
    setStatus('Dona rangi saqlandi.');
  });
});
