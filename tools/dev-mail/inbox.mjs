// A mail server for development: takes every email, sends none. SMTP on 1025, web page on 8025.
// (Mailpit in docker-compose does the same; use this when Docker is not available.)
//
//   node tools/dev-mail/inbox.mjs        then open http://localhost:8025
//
// GET /messages?to=address: JSON, newest first. Kept in memory (the last 500).
import { createServer } from 'node:http';
import { createServer as tcp } from 'node:net';

const messages = [];
const b64 = (s) => Buffer.from(s.replace(/\s/g, ''), 'base64').toString('utf8');
const qp = (s) => Buffer.from(s.replace(/=\r?\n/g, '').replace(/=([0-9A-F]{2})/g, (_, h) => String.fromCharCode(parseInt(h, 16))), 'latin1').toString('utf8');
const word = (s) => s.replace(/\?=\s+=\?/g, '?==?').replace(/=\?utf-8\?([bq])\?([^?]*)\?=/gi, (_, k, t) => (k.toLowerCase() === 'b' ? b64(t) : qp(t.replace(/_/g, ' '))));

function parse(raw) {
  const cut = raw.indexOf('\r\n\r\n');
  const head = raw.slice(0, cut).replace(/\r\n[ \t]+/g, ' ');
  const headers = Object.fromEntries(head.split('\r\n').map((l) => [l.slice(0, l.indexOf(':')).toLowerCase(), word(l.slice(l.indexOf(':') + 1).trim())]));
  const parts = {};
  const walk = (h, body) => {
    const type = /content-type:\s*([^;\r\n]+)/i.exec(h)?.[1]?.trim() ?? 'text/plain';
    const boundary = /boundary="?([^";\r\n]+)/i.exec(h)?.[1];
    if (boundary) {
      for (const p of body.split(`--${boundary}`).slice(1, -1)) {
        const t = p.replace(/^\r\n/, '');
        const i = t.indexOf('\r\n\r\n');
        walk(t.slice(0, i), t.slice(i + 4));
      }
      return;
    }
    const enc = (/content-transfer-encoding:\s*(\S+)/i.exec(h)?.[1] ?? '').toLowerCase();
    parts[type] = enc === 'base64' ? b64(body) : enc === 'quoted-printable' ? qp(body) : Buffer.from(body, 'latin1').toString('utf8');
  };
  walk(raw.slice(0, cut), raw.slice(cut + 4));
  return { headers, text: parts['text/plain'] ?? '', html: parts['text/html'] ?? '' };
}

tcp((socket) => {
  let buffer = '';
  let data = false;
  let to = [];
  const say = (s) => socket.write(`${s}\r\n`);
  say('220 dev inbox');
  socket.on('error', () => undefined);
  socket.on('data', (chunk) => {
    buffer += chunk.toString('latin1');
    for (;;) {
      if (data) {
        const end = buffer.indexOf('\r\n.\r\n');
        if (end < 0) return;
        const m = parse(buffer.slice(0, end).replace(/\r\n\.\./g, '\r\n.'));
        messages.unshift({ to, at: new Date().toISOString(), from: m.headers.from, replyTo: m.headers['reply-to'], subject: m.headers.subject, text: m.text, html: m.html });
        messages.length = Math.min(messages.length, 500);
        buffer = buffer.slice(end + 5);
        data = false;
        to = [];
        say('250 kept');
        continue;
      }
      const nl = buffer.indexOf('\r\n');
      if (nl < 0) return;
      const line = buffer.slice(0, nl);
      buffer = buffer.slice(nl + 2);
      const cmd = line.slice(0, 4).toUpperCase();
      if (cmd === 'RCPT') to.push(/<([^>]+)>/.exec(line)?.[1]?.toLowerCase());
      if (cmd === 'DATA') {
        data = true;
        say('354 go on');
      } else if (cmd === 'QUIT') {
        say('221 bye');
        socket.end();
      } else say('250 ok');
    }
  });
}).listen(1025, '127.0.0.1', () => console.log('SMTP on 127.0.0.1:1025'));

const esc = (s) => String(s ?? '').replace(/[&<>"]/g, (c) => `&#${c.charCodeAt(0)};`);
createServer((req, res) => {
  const url = new URL(req.url, 'http://localhost');
  const wanted = url.searchParams.get('to')?.toLowerCase();
  const list = messages.filter((m) => !wanted || m.to.includes(wanted));
  if (url.pathname === '/messages') {
    res.setHeader('content-type', 'application/json');
    res.end(JSON.stringify(list));
    return;
  }
  res.setHeader('content-type', 'text/html; charset=utf-8');
  res.setHeader('content-security-policy', "default-src 'none'; style-src 'unsafe-inline'; frame-src 'self' about:");
  res.end(`<title>Dev inbox</title><body style="font-family:Arial;max-width:800px;margin:24px auto"><h1>Dev inbox (${list.length})</h1>${list
    .map((m) => `<details><summary><b>${esc(m.subject)}</b> to ${esc(m.to)} ${esc(m.at)}</summary><pre style="white-space:pre-wrap">From: ${esc(m.from)}\n\n${esc(m.text)}</pre><iframe sandbox srcdoc="${esc(m.html)}" style="width:100%;height:320px;border:1px solid #ccc"></iframe></details>`)
    .join('')}`);
}).listen(8025, '127.0.0.1', () => console.log('Inbox on http://localhost:8025'));
