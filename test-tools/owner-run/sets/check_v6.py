import json, os, re, subprocess, sys, glob
from concurrent.futures import ProcessPoolExecutor
D=sys.argv[1]
idx=json.load(open(D+'/_index.json'))
def text(x):
    p=os.path.join(D,x['folder'],x['file'])
    if x['rendering']=='typed':
        return subprocess.run(['pdftotext','-layout',p,'-'],capture_output=True,text=True).stdout
    tag='/tmp/c6_'+x['file'][:-4]
    subprocess.run(['pdftoppm','-r','250','-gray','-png',p,tag],check=True)
    t=''
    for f in sorted(glob.glob(tag+'*.png')):
        t+=subprocess.run(['tesseract',f,'-','--psm','6'],capture_output=True,text=True).stdout; os.remove(f)
    return t
def one(x):
    t=re.sub(r'\s+',' ',text(x)); dt=re.sub(r'\D','',t)
    def ok(v):
        dv=re.sub(r'\D','',v)
        return v in t or (len(dv)>=4 and dv in dt)
    return x['file'],x['rendering'],[e for e in x['expected'] if not ok(e[1])],len(x['expected'])
with ProcessPoolExecutor(3) as ex: res=list(ex.map(one,idx['documents']))
typed_bad=[r for r in res if r[1]=='typed' and r[2]]
img_bad=[r for r in res if r[1]!='typed' and r[2]]
print('documents',len(res),'expected values',sum(r[3] for r in res))
print('typed docs with a value not found in text (generator bug):',len(typed_bad)); [print(' ',r) for r in typed_bad]
print('image/scanned values OCR could not read (hard pages):',sum(len(r[2]) for r in img_bad),'in',len(img_bad),'docs')
for r in img_bad: print(' ',r[0][13:],r[1],[e[0]+':'+e[1] for e in r[2]])
if len(sys.argv) > 2 and sys.argv[2] == '--annotate':
    bad = {r[0]: r[2] for r in res}
    for x in idx['documents']:
        x['hard_for_ocr'] = [e[1] for e in bad.get(x['file'], [])] if x['rendering'] != 'typed' else []
    json.dump(idx, open(D + '/_index.json', 'w'), indent=1)
    print('annotated', sum(len(x['hard_for_ocr']) for x in idx['documents']))
