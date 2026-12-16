import { useCall } from "../core";
import { open } from "../nav";
import type { CreditGroup, PersonInfo } from "../types";
import { Row } from "../ui/Row";

const groupTitles: Record<CreditGroup["kind"], string> = {
  MoviesActing: "Movies",
  MoviesDirecting: "Movies directed",
  MoviesWriting: "Movies written",
  ShowsActing: "Shows",
  ShowsDirecting: "Shows directed",
  ShowsWriting: "Shows written",
};

/** A person (tv.md, Person): their photo, life and biography, then what they're in. */
export function Person({ id }: { id: string }) {
  const person = useCall<PersonInfo>("person", { personId: id }, [id]);
  const p = person.value;
  if (person.error && !p) {
    return (
      <div class="screen">
        <p class="error">Can't load this person: {person.error.message || person.error.kind}.</p>
      </div>
    );
  }
  if (!p) return <div class="screen" />;
  return (
    <div class="screen details person">
      <div class="details-scroll">
        <div class="person-head">
          {p.photoUri && <img class="photo" src={p.photoUri} alt="" />}
          <div>
            <h1>{p.name}</h1>
            {p.lifeSummary && <p class="facts-line">{p.lifeSummary}</p>}
            <p class="description bio">{p.bio}</p>
          </div>
        </div>
        {p.credits.map((g) => (
          <Row key={g.kind} title={groupTitles[g.kind] ?? g.kind} cards={g.titles} onOpen={(c) => open({ kind: "details", id: c.id })} />
        ))}
      </div>
    </div>
  );
}
