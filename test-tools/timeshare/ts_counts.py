"""Task 0289: what a built part holds, per document type, per state, per era and per kind (counts only, never a value).

    python ts_counts.py <test-pdfs>/watched-drops-ts1w/_index.json
"""
import collections, json, re, sys


def counts(idx):
    c = {k: collections.Counter() for k in ('era', 'type', 'rendering', 'licence_state', 'deal_state', 'foreign', 'kind', 'must_not',
                                           'not_human_readable')}
    era_of = {x['folder']: x.get('era', '?') for x in idx['contracts']}
    for x in idx['contracts']:
        c['era'][x.get('era', '?')] += 1
        for role, st in (x.get('states') or {}).items():
            if st:
                c['deal_state'][f'{role}:{st}'] += 1
        if x.get('foreign'):
            c['foreign'][x['foreign']] += 1
    for d in idx['documents']:
        t = re.sub(r', [A-Z]{2,3} \(image\)$', ' (image)', d['type'])
        c['type'][t] += 1
        c['rendering'][d['rendering'].split(' (')[0]] += 1
        m = re.search(r'US driver license copy, ([A-Z]{2})', d['type'])
        if m:
            c['licence_state'][m.group(1)] += 1
        for e in d['expected']:
            c['kind'][e[0]] += 1
        for e in d.get('not_human_readable', []):
            c['not_human_readable'][f"{era_of.get(d['folder'], '?')} {e[4] if len(e) > 4 else ''}".strip()] += 1
        for e in d['must_not']:
            c['must_not'][e[0].split(' (')[0] if not e[0].startswith('look-alike') else 'look-alike'] += 1
    return c


if __name__ == '__main__':
    idx = json.load(open(sys.argv[1], encoding='utf-8'))
    c = counts(idx)
    print(f"{idx['set']}: {len(idx['contracts'])} cases, {len(idx['documents'])} documents, "
          f"{sum(c['kind'].values())} values to cover, {sum(c['must_not'].values())} must-not")
    for k in ('era', 'type', 'rendering', 'foreign', 'kind', 'must_not', 'not_human_readable'):
        print(f'{k}:', ', '.join(f'{n} {v}' for n, v in sorted(c[k].items(), key=lambda x: (-x[1], x[0]))))
    print(f"licence states ({len(c['licence_state'])} of 51):", ' '.join(f'{s}{n}' for s, n in sorted(c['licence_state'].items())))
    print(f"deal states:", ' '.join(f'{s} {n}' for s, n in sorted(c['deal_state'].items())))
