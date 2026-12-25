/** The icons of the prototype that are in use, and `back`, as the content of a 24 × 24 SVG. */
export const ICONS = {
  back: '<path d="m15 18-6-6 6-6"/>',
  bolt: '<path d="m13 2-9 12h7l-1 8 10-12h-7l1-8Z"/>',
  chat:
    '<path d="M21 11a9 9 0 0 1-9 9 10 10 0 0 1-3-.5l-5 1.5 1.5-5A9 9 0 1 1 21 11Z"/><path d="M8 11h.01m4 0h.01m4 0h.01" stroke-width="3"/>',
  chevron: '<path d="m9 18 6-6-6-6"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  close: '<path d="m6 6 12 12M6 18 18 6"/>',
  down: '<path d="m6 9 6 6 6-6"/>',
  factory: '<path d="M3 21V8l6 4V8l6 4V3h4l2 18zM7 17h1m4 0h1m4 0h1"/>',
  file: '<path d="M5 3h9l5 5v13H5zM14 3v6h5M9 13h6M9 17h6"/>',
  filter:
    '<path d="M3 6h18M6 12h12M9 18h6"/><circle cx="8" cy="6" r="2" fill="white"/><circle cx="16" cy="12" r="2" fill="white"/>',
  gear:
    '<circle cx="12" cy="12" r="3"/><path d="m10 2-1 3-3 1-3-1-2 4 3 2v3l-3 2 2 4 3-1 3 1 1 3h4l1-3 3-1 3 1 2-4-3-2v-3l3-2-2-4-3 1-3-1-1-3z" transform="translate(2 2) scale(.83)"/>',
  headset: '<path d="M3 13v-1a9 9 0 0 1 18 0v1M3 13h4v7H5a2 2 0 0 1-2-2zm18 0h-4v7h2a2 2 0 0 0 2-2zM17 20h-5"/>',
  heart:
    '<path d="M20.8 8.6c0 4-4.8 7.5-8.8 11.4C8 16.1 3.2 12.6 3.2 8.6A4.6 4.6 0 0 1 12 6.5a4.6 4.6 0 0 1 8.8 2.1Z"/>',
  list: '<rect x="5" y="3" width="14" height="18" rx="2"/><path d="M9 8h6M9 12h6M9 16h6"/>',
  mail: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="m3 7 9 6 9-6"/>',
  menu: '<path d="M4 6h16M4 12h16M4 18h16"/>',
  phone:
    '<path d="M22 16.9v3a2 2 0 0 1-2.2 2 18 18 0 0 1-7.8-2.8 18 18 0 0 1-5.5-5.5A18 18 0 0 1 3.6 5.8 2 2 0 0 1 5.6 3h3a2 2 0 0 1 2 1.7l.6 3.2a2 2 0 0 1-.6 2.1l-1.3 1.3a14 14 0 0 0 5.5 5.5l1.3-1.3a2 2 0 0 1 2.1-.6l3.2.6a2 2 0 0 1 .6 1.4Z"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-4-4"/>',
  shield: '<path d="m12 3 8 3v6c0 5-4 8-8 10-4-2-8-5-8-10V6l8-3Z"/><path d="m8 12 3 3 5-6"/>',
  tool: '<path d="M14.3 6.7a5 5 0 0 0-6.7 6.7l-5 5a2.2 2.2 0 0 0 3.1 3.1l5-5a5 5 0 0 0 6.7-6.7l-3.2 3.2-3.2-3.2z"/>',
} as const;

export type IconName = keyof typeof ICONS;
