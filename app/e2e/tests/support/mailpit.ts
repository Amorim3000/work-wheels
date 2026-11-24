import { expect } from '@playwright/test';
import { env } from './env';

interface Summary { ID: string; Subject: string; Created: string }

/** Polls the real Mailpit inbox (no sleeps): resolves with the activation/recovery link once the mail has arrived. */
export async function linkFromMail(to: string, subject: RegExp): Promise<string> {
  let message: Summary | undefined;
  await expect.poll(async () => {
    const r = await fetch(`${env.mailpit}/api/v1/search?query=${encodeURIComponent(`to:"${to}"`)}`);
    const body = await r.json() as { messages: Summary[] };
    message = body.messages.find((m) => subject.test(m.Subject));
    return !!message;
  }, { message: `mail to ${to} (${subject})`, timeout: 30_000, intervals: [250, 500, 1000] }).toBe(true);
  const full = await (await fetch(`${env.mailpit}/api/v1/message/${message!.ID}`)).json() as { Text: string };
  const link = full.Text.match(/https?:\/\/\S+/)?.[0];
  if (!link) throw new Error('no link in mail');
  return link;
}

export async function mailCount(to: string): Promise<number> {
  const r = await fetch(`${env.mailpit}/api/v1/search?query=${encodeURIComponent(`to:"${to}"`)}`);
  return ((await r.json()) as { messages: unknown[] }).messages.length;
}
