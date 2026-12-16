// The menu's icons: simple strokes, drawn here (24-unit grid).

const paths: Record<string, string> = {
  search: "M10.5 4a6.5 6.5 0 1 1 0 13a6.5 6.5 0 0 1 0-13zM15.5 15.5L20 20",
  home: "M4 11l8-7l8 7M6 9.5V20h4.5v-6h3v6H18V9.5",
  movies: "M4 5h16v14H4zM4 9h16M4 15h16M8 5v4M16 5v4M8 15v4M16 15v4",
  shows: "M3.5 7h17v11h-17zM8 3.5l4 3.5l4-3.5M8 21h8",
  music: "M9 18V6l11-2v12M9 18a3 3 0 1 1-6 0a3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0a3 3 0 0 1 6 0z",
  podcasts: "M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0v-5a3 3 0 0 1 3-3zM6 11a6 6 0 0 0 12 0M12 17v3.5",
  live: "M12 12h.01M8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7M5.6 5.6a9 9 0 0 0 0 12.8M18.4 5.6a9 9 0 0 1 0 12.8",
  star: "M12 3.5l2.6 5.4l5.9.8l-4.3 4.1l1 5.8L12 16.9l-5.2 2.7l1-5.8l-4.3-4.1l5.9-.8z",
  profile: "M12 4a4 4 0 1 1 0 8a4 4 0 0 1 0-8zM4.5 20c1.2-3.5 4-5 7.5-5s6.3 1.5 7.5 5",
};

export type IconName = keyof typeof paths;

export function Icon({ name, size = 36 }: { name: IconName; size?: number }) {
  return (
    <svg class="icon" width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
      <path d={paths[name]} fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" />
    </svg>
  );
}
