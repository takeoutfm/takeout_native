#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Try the compilation-albums rule (compilation-albums.md) on MusicBrainz's data.

    python3 -I docs/design/compilation-albums-check.py "Eagles" "Legacy"

Prints every version of the compilation, disc by disc, with the album each disc matched or
why it didn't. MusicBrainz answers are cached in ./mb-cache (it throttles hard: one request
a second, retrying while it says it's busy). The server would use its own stored releases
instead; this fetches the same data (an artist's release groups, their releases and media).
"""
import json, os, re, sys, time, unicodedata, urllib.parse, urllib.request

CACHE = 'mb-cache'
AGENT = 'TakeoutFM-compilation-check/0.1 ( https://takeoutfm.com )'
VIDEO = {'DVD', 'DVD-Video', 'Blu-ray', 'VHS', 'DVD-Audio'}
TARGET_TYPES = {'Live', 'Soundtrack'}  # besides none: studio, live and soundtrack albums


def mb(path):
    os.makedirs(CACHE, exist_ok=True)
    f = os.path.join(CACHE, re.sub(r'[^A-Za-z0-9]+', '_', path)[:180] + '.json')
    if not os.path.exists(f):
        for i in range(1, 16):
            req = urllib.request.Request('https://musicbrainz.org/ws/2/' + path, headers={'User-Agent': AGENT})
            try:
                body = urllib.request.urlopen(req, timeout=30).read()
                if b'"error"' not in body[:40]:
                    open(f, 'wb').write(body)
                    break
            except OSError:
                pass
            time.sleep(i * 2)
        else:
            sys.exit('MusicBrainz gave up: ' + path)
        time.sleep(1)
    return json.load(open(f))


def paged(path, key):
    out, off = [], 0
    while True:
        p = mb(f'{path}&limit=100&offset={off}')
        out += p[key]
        off += 100
        if off >= p[key[:-1] + '-count']:  # release-count, release-group-count
            return out


def norm(s):
    s = unicodedata.normalize('NFKD', s).casefold()
    s = re.sub(r'\s*[\(\[]\s*(\d+|cd\s*\d+|disc\s*\d+)\s*[\)\]]\s*$', '', s)  # (1), [CD 2]
    s = re.sub(r'\s+(cd|disc)\s*\d+\s*$', '', s)                            # CD1
    s = re.sub(r'\s*[\(\[].*?[\)\]]', '', s)                                # (2024 remaster)
    s = re.sub(r'^the\s+', '', s)
    return re.sub(r'[^a-z0-9]', '', s)


def distance(x, y):
    p = list(range(len(y) + 1))
    for i, c in enumerate(x, 1):
        q = [i]
        for j, d in enumerate(y, 1):
            q.append(min(p[j] + 1, q[j - 1] + 1, p[j - 1] + (c != d)))
        p = q
    return p[-1]


def main(artist_name, title):
    a = mb('artist?query=' + urllib.parse.quote(f'artist:"{artist_name}"') + '&fmt=json&limit=1')['artists'][0]
    print('artist:', a['name'], a['id'])
    albums = paged(f"release-group?artist={a['id']}&type=album&fmt=json", 'release-groups')
    targets = [g for g in albums if set(g.get('secondary-types', [])) <= TARGET_TYPES]
    want = unicodedata.normalize('NFKC', title).casefold()
    comps = [g for g in albums if 'Compilation' in g.get('secondary-types', [])
             and unicodedata.normalize('NFKC', g['title']).casefold() == want]
    if not comps:
        sys.exit('no compilation named that; compilations: ' +
                 ', '.join(g['title'] for g in albums if 'Compilation' in g.get('secondary-types', [])))

    counts, official = {}, {}

    def track_counts(g):  # every disc's and every album total's track count, of any release
        if g['id'] not in counts:
            rels = paged(f"release?release-group={g['id']}&fmt=json&inc=media", 'releases')
            official[g['id']] = any(r.get('status') == 'Official' for r in rels)
            s = set()
            for r in rels:
                ms = [m.get('track-count') or 0 for m in r['media'] if m.get('format') not in VIDEO]
                s.update(ms)
                s.add(sum(ms))
            counts[g['id']] = s
        return counts[g['id']]

    def candidates(name):
        n = norm(name)
        if not n:
            return []
        exact = [g for g in targets if norm(g['title']) == n]
        return exact or ([g for g in targets if distance(norm(g['title']), n) <= 1] if len(n) >= 8 else [])

    for cg in comps:
        print(f"\n=== {cg['title']} ({cg.get('first-release-date')}, {cg.get('secondary-types')})")
        for r in paged(f"release?release-group={cg['id']}&fmt=json&inc=media", 'releases'):
            audio = [m for m in r['media'] if m.get('format') not in VIDEO]
            print(f"\n  {r['id'][:8]} {r.get('date')} {r.get('country')}: {len(audio)} audio discs of {len(r['media'])}")
            for m in r['media']:
                t, n = m.get('title') or '', m.get('track-count')
                if m.get('format') in VIDEO:
                    print(f"    {m['position']:>2} {t[:34]:34} {n:>3}  (video, skipped)")
                    continue
                c = [g for g in candidates(t) if g['id'] != cg['id']]
                ok = [g for g in c if (n in track_counts(g) or n % 2 == 0 and n // 2 in track_counts(g)) and official[g['id']]]
                g = max(ok, key=lambda g: (not g.get('secondary-types'), bool(g.get('first-release-date')))) if ok else None
                why = ''
                if c and not ok:
                    why = '  REJECTED: ' + '; '.join(
                        f"{x['title']} {sorted(track_counts(x))}{'' if official[x['id']] else ' not official'}" for x in c)
                elif g and n not in track_counts(g):
                    why = '  (mono + stereo)'
                elif len(ok) > 1:
                    why = f'  (chose from {len(ok)})'
                res = f"{g['title']} ({(g.get('first-release-date') or '?')[:4]})" if g else '-'
                print(f"    {m['position']:>2} {t[:34]:34} {n:>3} -> {res}{why}")


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
