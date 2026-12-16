/** A section a later phase fills in (docs/design/tizen.md, Phases). */
export function Later({ title, phase }: { title: string; phase: number }) {
  return (
    <div class="screen empty">
      <h1>{title}</h1>
      <p class="muted">Arrives in phase {phase}.</p>
    </div>
  );
}
