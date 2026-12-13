"""0346 part 2: EXPLAIN (GENERIC_PLAN) every dumped statement in the throwaway database lv_0346_core only."""
import re, subprocess, sys, json
dump, out = sys.argv[1], sys.argv[2]
blocks = re.split(r'^=== (\S+)\n', open(dump, encoding='utf-8').read(), flags=re.M)[1:]
stmts = list(zip(blocks[0::2], blocks[1::2]))
def to_dollar(sql):
    n = {}
    def named(m):
        k = m.group(1)
        if k not in n: n[k] = len(n) + 1
        return '$%d' % n[k]
    sql = re.sub(r'(?<!:):([a-zA-Z_][a-zA-Z0-9_]*)', named, sql)   # :name, not ::type
    i = [len(n)]
    def q(m):
        i[0] += 1; return '$%d' % i[0]
    return re.sub(r'\?', q, sql)
res = []
for name, sql in stmts:
    s = to_dollar(sql.strip().rstrip(';'))
    p = subprocess.run(['docker', 'exec', '-i', 'lv-0346-pg', 'psql', '-h', '127.0.0.1', '-U', 'lv0346', '-d', 'lv_0346_core',
                        '-X', '-At', '-v', 'ON_ERROR_STOP=1'], input='EXPLAIN (GENERIC_PLAN, FORMAT JSON) ' + s + ';',
                       capture_output=True, text=True, encoding='utf-8')
    if p.returncode != 0:
        res.append({'name': name, 'error': p.stderr.strip().splitlines()[0] if p.stderr.strip() else 'error'}); continue
    plan = json.loads(p.stdout)[0]['Plan']
    seq = []
    def walk(node):
        if node.get('Node Type') == 'Seq Scan': seq.append((node.get('Relation Name'), node.get('Plan Rows')))
        for c in node.get('Plans', []): walk(c)
    walk(plan)
    res.append({'name': name, 'cost': plan['Total Cost'], 'seq': seq})
with open(out, 'w', encoding='utf-8') as f:
    for r in sorted(res, key=lambda r: -r.get('cost', -1)):
        if 'error' in r: f.write('%-60s ERROR %s\n' % (r['name'], r['error'][:150]))
        else: f.write('%-60s cost %12.0f  seq: %s\n' % (r['name'], r['cost'], ', '.join('%s(%s)' % s for s in r['seq']) or '-'))
print(open(out, encoding='utf-8').read())
