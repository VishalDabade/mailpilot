/**
 * The AI assistant is a design preview (UI only): these example results are made in the browser from
 * what was typed, so the screens can be tried. Nothing is sent to an AI service; the real one comes later.
 */

export type AiMode = 'subject' | 'write' | 'improve';
export type AiTone = 'friendly' | 'professional' | 'urgent' | 'playful';
export type AiLength = 'short' | 'medium' | 'long';

export interface AiRequest {
  mode: AiMode;
  /** What the email is about, or the text to improve. */
  prompt: string;
  tone: AiTone;
  length: AiLength;
  /** Who it is for, e.g. "existing customers". */
  audience?: string;
}

const OPENERS: Record<AiTone, string[]> = {
  friendly: ['Good news', 'Something for you', 'You’ll like this'],
  professional: ['Update', 'Announcing', 'Now available'],
  urgent: ['Last chance', 'Ends tonight', 'Only a few hours left'],
  playful: ['Psst…', 'Guess what?', 'Ta-da!'],
};

const CLOSERS: Record<AiTone, string> = {
  friendly: 'We’d love to hear what you think.',
  professional: 'Please get in touch if you have any questions.',
  urgent: 'Don’t miss out: the offer ends soon.',
  playful: 'Go on, take a look. You know you want to.',
};

/** The topic in a few words, capitalised, from what was typed. */
function topicOf(prompt: string): string {
  const t = prompt
    .trim()
    .replace(/\s+/g, ' ')
    .replace(/[.!?]+$/, '');
  if (!t) return 'our latest news';
  const short = t.split(' ').slice(0, 8).join(' ');
  return short.charAt(0).toLowerCase() + short.slice(1);
}

function capital(s: string): string {
  return s.charAt(0).toUpperCase() + s.slice(1);
}

function sentences(length: AiLength): number {
  return length === 'short' ? 2 : length === 'medium' ? 3 : 5;
}

/** Three example results for the request. */
export function sampleResults(r: AiRequest): string[] {
  const topic = topicOf(r.prompt);
  const who = r.audience?.trim() ? r.audience.trim() : 'you';
  const openers = OPENERS[r.tone];
  if (r.mode === 'subject') {
    return [
      `${openers[0]}: ${topic}`,
      `${capital(topic)}, ${r.tone === 'urgent' ? 'today only' : 'made for ' + who}`,
      `${openers[1]} {{first_name | "there"}}: ${topic}`,
    ];
  }
  const body = [
    `Hi {{first_name | "there"}},`,
    `${openers[2]}: ${topic}.`,
    `We put this together for ${who}, so it is quick to read and easy to act on.`,
    'Here is what changes for you, and what to do next.',
    'It takes less than a minute to get started.',
    CLOSERS[r.tone],
  ];
  if (r.mode === 'improve') {
    const original = r.prompt.trim() || 'Your text';
    const clean = capital(original.replace(/\s+/g, ' ').trim());
    return [
      clean.endsWith('.') ? clean : `${clean}.`,
      `${capital(topic)}. ${CLOSERS[r.tone]}`,
      `${openers[0]}: ${topic}. ${CLOSERS[r.tone]}`,
    ];
  }
  const n = sentences(r.length);
  return [0, 1, 2].map((v) =>
    [body[0], ...body.slice(1 + v, 1 + v + n - 1), body[body.length - 1]].join('\n'),
  );
}
