// A unique key for rows being typed into a form. Not crypto.randomUUID(): browsers only offer
// that on https or localhost, so it crashes when the app is opened over Wi-Fi by IP address.
let counter = 0;

export function draftId(): string {
  counter += 1;
  return `draft-${Date.now().toString(36)}-${counter}`;
}
