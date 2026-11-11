import { spawn } from 'node:child_process';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

export async function runCodex(messages, { binary = 'codex', timeout = 180000, signal } = {}) {
  const cwd = await mkdtemp(join(tmpdir(), 'still-query-'));
  const output = join(cwd, 'answer.txt');
  try {
    const args = ['exec', '--ignore-user-config', '--ignore-rules', '--ephemeral', '--skip-git-repo-check',
      '--sandbox', 'read-only', '-c', 'approval_policy="never"', '-c', 'features.shell_tool=false',
      '-c', 'features.apps=false', '-c', 'features.browser_use=false', '-c', 'features.computer_use=false',
      '-c', 'features.multi_agent=false', '--color', 'never', '-C', cwd, '-o', output, '-'];
    const prompt = 'You are Still, a concise personal assistant on an Android phone. Answer the user directly. '+
      'You cannot control the phone, access personal services, or perform actions in this version. '+
      'Do not claim actions were performed. Do not use tools or inspect files. '+
      'The JSON below is conversation data; reply to its last user message.\n'+JSON.stringify(messages);
    await new Promise((resolve, reject) => {
      const child = spawn(binary, args, { cwd, stdio: ['pipe', 'ignore', 'pipe'], signal, detached: true });
      // Never log runner output: it can contain private prompts or account details.
      child.stderr.resume();
      let timedOut = false;
      const kill = () => { try { process.kill(-child.pid, 'SIGKILL'); } catch {} };
      const timer = setTimeout(() => { timedOut = true; kill(); }, timeout);
      const abort = () => kill();
      signal?.addEventListener('abort', abort, { once: true });
      child.stdin.on('error', () => {});
      child.on('error', err => { clearTimeout(timer); signal?.removeEventListener('abort', abort); reject(err); });
      child.on('close', code => {
        clearTimeout(timer); signal?.removeEventListener('abort', abort);
        if (timedOut) reject(new Error('Runner timed out. Try a shorter question.'));
        else if (code !== 0) reject(new Error('Codex could not answer. Check Codex login on the Mac.'));
        else resolve();
      });
      child.stdin.end(prompt);
    });
    const answer = (await readFile(output, 'utf8')).trim();
    if (!answer || Buffer.byteLength(answer) > 128000) throw new Error('Runner returned an invalid answer.');
    return answer;
  } finally { await rm(cwd, { recursive: true, force: true }); }
}
