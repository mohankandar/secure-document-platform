/**
 * Design chat 13 Dec 18:30 (A 18:13): a page LexaVault holds as unreadable (UNREAD_PAGE) is held for a person before
 * review; that is true review, not a detection miss. In the as-proposed pass the stand-in reviewer accepts it unchanged,
 * so its values are readable in the delivered file. Such a value is listed apart ("unreadable page accepted unchanged"),
 * never as a detection leak; a value readable on any other page is a leak as before.
 */
export const UNREAD_ACCEPTED = 'unreadable page accepted unchanged';

/** A value's state on a delivered page: 'covered', a leak ('missed'), or UNREAD_ACCEPTED on a page held as unreadable. */
export function valueState(readable, unreadPage) {
  if (!readable) return 'covered';
  return unreadPage ? UNREAD_ACCEPTED : 'missed';
}

