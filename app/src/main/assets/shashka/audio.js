const SOUND_ROOT = './audio/';
let voiceIndex = {};
let speechEnabled = true;
let effectsEnabled = true;
let queue = Promise.resolve();
let currentVoice = null;
let currentResolve = null;
let generation = 0;

const indexReady = fetch(`${SOUND_ROOT}voice/index.json`)
  .then((response) => response.ok ? response.json() : {})
  .then((index) => { voiceIndex = index || {}; })
  .catch(() => { voiceIndex = {}; });

function playVoiceClip(key, token) {
  const path = voiceIndex[key];
  if (!speechEnabled || !path || token !== generation) return Promise.resolve(false);
  return new Promise((resolve) => {
    const audio = new Audio(`${SOUND_ROOT}${path}`);
    audio.preload = 'auto';
    audio.volume = 1;
    currentVoice = audio;
    let finished = false;
    let watchdog = setTimeout(() => done(false), 30000);
    const done = (played) => {
      if (finished) return;
      finished = true;
      clearTimeout(watchdog);
      if (currentVoice === audio) {
        currentVoice = null;
        currentResolve = null;
      }
      resolve(played);
    };
    currentResolve = done;
    audio.addEventListener('ended', () => done(true), { once: true });
    audio.addEventListener('error', () => done(false), { once: true });
    audio.addEventListener('loadedmetadata', () => {
      clearTimeout(watchdog);
      const duration = Number.isFinite(audio.duration) ? Math.max(5000, Math.ceil(audio.duration * 1000) + 5000) : 30000;
      watchdog = setTimeout(() => done(false), duration);
    }, { once: true });
    try {
      const playResult = audio.play();
      if (playResult && typeof playResult.catch === 'function') playResult.catch(() => done(false));
    } catch {
      done(false);
    }
  });
}

export function speakKeys(...keys) {
  if (!speechEnabled) return Promise.resolve(false);
  const sequence = keys.flat().filter(Boolean);
  const token = generation;
  queue = queue.then(async () => {
    await indexReady;
    let allPlayed = true;
    for (const key of sequence) {
      if (!speechEnabled || token !== generation) return false;
      const played = await playVoiceClip(key, token);
      if (!played) {
        allPlayed = false;
        continue;
      }
      await new Promise((resolve) => setTimeout(resolve, 70));
    }
    return allPlayed;
  }).catch(() => false);
  return queue;
}

export function speakWelcome() {
  return speakKeys('welcome');
}

export function stopSpeech() {
  generation += 1;
  try {
    window.ShashkaSpeech?.stop?.();
  } catch {}
  const resolve = currentResolve;
  if (currentVoice) {
    currentVoice.pause();
    currentVoice.currentTime = 0;
  }
  if (resolve) resolve(false);
  currentVoice = null;
  currentResolve = null;
  queue = Promise.resolve();
}

export function setSpeechEnabled(enabled) {
  speechEnabled = Boolean(enabled);
  if (!speechEnabled) stopSpeech();
  return speechEnabled;
}

export function isSpeechEnabled() {
  return speechEnabled;
}

export function setEffectsEnabled(enabled) {
  effectsEnabled = Boolean(enabled);
  return effectsEnabled;
}

export function playEffect(name) {
  if (!effectsEnabled) return Promise.resolve(false);
  const safeName = ['move', 'win', 'loss'].includes(name) ? name : 'move';
  return new Promise((resolve) => {
    const audio = new Audio(`${SOUND_ROOT}effects/${safeName}.wav`);
    audio.preload = 'auto';
    audio.volume = name === 'move' ? 0.92 : 0.82;
    let finished = false;
    const done = (played) => {
      if (finished) return;
      finished = true;
      resolve(played);
    };
    audio.addEventListener('ended', () => done(true), { once: true });
    audio.addEventListener('error', () => done(false), { once: true });
    try {
      const playResult = audio.play();
      if (playResult && typeof playResult.catch === 'function') playResult.catch(() => done(false));
    } catch {
      done(false);
    }
  });
}
