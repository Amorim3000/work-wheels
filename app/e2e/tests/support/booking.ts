import type { Page } from '@playwright/test';

/** WW-302: the one booking form (Book a vehicle). Dates and times are typed as a person would, in the browser's time zone. */
export const bookingForm = (page: Page) => page.getByRole('form', { name: 'Book a vehicle' });

const pad = (n: number) => String(n).padStart(2, '0');

/** An instant as the form shows it: dd/mm/yyyy and hh:mm in local time (the browser runs in this process's time zone). */
export function localParts(iso: string) {
  const at = new Date(iso);
  return {
    date: `${pad(at.getDate())}/${pad(at.getMonth() + 1)}/${at.getFullYear()}`,
    time: `${pad(at.getHours())}:${pad(at.getMinutes())}`,
  };
}

/** "dd/mm/yyyy, hh:mm", as the form's suggestions are worded. */
export const dayTime = (iso: string) => {
  const { date, time } = localParts(iso);
  return `${date}, ${time}`;
};

/** Fills the form: start "now" picks Now; an ISO instant picks Scheduled and types its local date and time. */
export async function fillBooking(page: Page, values: { hub?: string; hubId?: string; type?: string; start?: string; minutes?: number }) {
  const form = bookingForm(page);
  if (values.hub) await form.getByLabel('Hub').selectOption({ label: values.hub });
  if (values.hubId) await form.getByLabel('Hub').selectOption(values.hubId);
  if (values.type) await form.getByLabel('Vehicle type').selectOption(values.type);
  if (values.start === 'now') await form.getByRole('radio', { name: 'Now' }).check();
  else if (values.start) {
    await form.getByRole('radio', { name: 'Scheduled' }).check();
    const { date, time } = localParts(values.start);
    await form.getByRole('textbox', { name: /^Date/ }).fill(date);
    await form.getByRole('textbox', { name: /^Time/ }).fill(time);
  }
  if (values.minutes !== undefined) await form.getByLabel('Duration (minutes)').fill(String(values.minutes));
}
