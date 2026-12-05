let context = null;
let master = null;
let timer = null;
let loopStarted = false;
const chordSet = [
  [146.83, 174.61, 220.00], // D minor
  [116.54, 146.83, 174.61], // B-flat
  [130.81, 164.81, 196.00], // C
  [110.00, 130.81, 164.81], // A minor
];
const topNotes = [293.66, 349.23, 392.00, 349.23, 329.63, 293.66, 261.63, 293.66];

function tone(frequency, start, duration, peak, kind = 'sine') {
  if (!context || !master) return;
  const osc = context.createOscillator();
  const gain = context.createGain();
  osc.type = kind;
  osc.frequency.setValueAtTime(frequency, start);
  gain.gain.setValueAtTime(0.0001, start);
  gain.gain.exponentialRampToValueAtTime(Math.max(0.0002, peak), start + Math.min(0.5, duration * 0.24));
  gain.gain.setValueAtTime(Math.max(0.0002, peak), start + duration * 0.55);
  gain.gain.exponentialRampToValueAtTime(0.0001, start + duration);
  osc.connect(gain).connect(master);
  osc.start(start);
  osc.stop(start + duration + 0.05);
}

function scheduleCycle(startAt) {
  if (!context || !master) return;
  const bar = 3.5;
  chordSet.forEach((chord, index) => {
    const start = startAt + index * bar;
    for (const hz of chord) tone(hz, start, bar * 0.96, 0.012, 'sine');
    const first = index * 2;
    tone(topNotes[first], start + 0.2, 1.6, 0.019, 'triangle');
    tone(topNotes[first + 1], start + 1.25, 1.8, 0.014, 'sine');
    tone(topNotes[(first + 2) % topNotes.length], start + 2.35, 1.1, 0.012, 'triangle');
  });
}

export async function startHomeMusic() {
  if (loopStarted) {
    if (context?.state === 'suspended') await context.resume().catch(() => {});
    return;
  }
  const AudioContextClass = window.AudioContext || window.webkitAudioContext;
  if (!AudioContextClass) return;
  context = new AudioContextClass();
  master = context.createGain();
  master.gain.value = 0.75;
  master.connect(context.destination);
  await context.resume().catch(() => {});
  loopStarted = true;
  scheduleCycle(context.currentTime + 0.08);
  timer = window.setInterval(() => {
    if (context?.state === 'running') scheduleCycle(context.currentTime + 0.08);
  }, 14000);
}

export function stopHomeMusic() {
  if (!context || !master) return;
  loopStarted = false;
  if (timer) window.clearInterval(timer);
  timer = null;
  const oldContext = context;
  master.gain.cancelScheduledValues(oldContext.currentTime);
  master.gain.setTargetAtTime(0.0001, oldContext.currentTime, 0.16);
  window.setTimeout(() => oldContext.close().catch(() => {}), 900);
  context = null;
  master = null;
}
