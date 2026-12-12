import sys,json,glob,re,collections,numpy as np,cv2,onnxruntime as ort
S=sys.argv[1]+'/export/'; D='C:/dev/Meridyen_Training/dataset/'
s=ort.InferenceSession(S+'bench_416.onnx',providers=['CPUExecutionProvider'])
def iou(a,b):
    w=max(0,min(a[2],b[2])-max(a[0],b[0]));h=max(0,min(a[3],b[3])-max(a[1],b[1]));i=w*h
    return i/((a[2]-a[0])*(a[3]-a[1])+(b[2]-b[0])*(b[3]-b[1])-i+1e-9)
def run(x,c,n=.45):
    o=s.run(None,{'images':x})[0][0]; r=[]
    k=o[4:].argmax(0); sc=o[4:].max(0)
    for i in np.argsort(-sc):
        if sc[i]<c: break
        cx,cy,w,h=o[:4,i]/416; b=np.clip([cx-w/2,cy-h/2,cx+w/2,cy+h/2],0,1)
        if all(q[0]!=k[i] or iou(q[2],b)<=n for q in r): r.append((int(k[i]),float(sc[i]),[float(v) for v in b]))
    return o,r
def pre(im): return (cv2.resize(im,(416,416))[:,:,::-1].transpose(2,0,1)[None]/255.).astype(np.float32)
res={c:[[0,0,0] for _ in range(3)] for c in (.25,.4,.5,.55,.6,.7)}; fs=glob.glob(D+'test/images/*')+glob.glob(D+'valid/images/*')
for f in fs:
    x=pre(cv2.imread(f)); gt=[]
    for l in open(f.replace('images','labels').rsplit('.',1)[0]+'.txt'):
        v=list(map(float,l.split())); 
        if len(v)==5: gt.append((int(v[0]),[v[1]-v[3]/2,v[2]-v[4]/2,v[1]+v[3]/2,v[2]+v[4]/2]))
        elif len(v)>5: xs,ys=v[1::2],v[2::2]; gt.append((int(v[0]),[min(xs),min(ys),max(xs),max(ys)]))
    for c in res:
        left=list(gt)
        for k,_,b in run(x,c)[1]:
            m=max((g for g in left if g[0]==k),key=lambda g:iou(g[1],b),default=None)
            if m and iou(m[1],b)>=.5: left.remove(m); res[c][k][0]+=1
            else: res[c][k][1]+=1
        for g in left: res[c][g[0]][2]+=1
for c,v in res.items(): print(c,'TP/FP/FN cop,masa,sandalye',v,'P %.2f R %.2f'%(sum(a[0] for a in v)/sum(a[0]+a[1] for a in v),sum(a[0] for a in v)/sum(a[0]+a[2] for a in v)))
g=lambda p:{re.match(r'(photo|video_\d+)',f.replace('\\','/').split('/')[-1]).group(0) for f in glob.glob(D+p+'/images/*')}
print('kaynak video train',g('train'),'test',g('test'))
f=[f for f in sorted(glob.glob(D+'test/images/video_01*')) if len({r[0] for r in run(pre(cv2.imread(f)),.5)[1]})==3][0]
im=cv2.resize(cv2.imread(f),(416,416)); cv2.imwrite(S+'reference_416.png',im); o,r=run(pre(im),.5)
idx=sorted({int(i) for i in np.argsort(-o[4:].max(0))[:40]}|set(range(0,3549,200)))
json.dump({'source':f.replace('\\','/').split('/')[-1],'anchors':[{'i':i,'v':[float(q) for q in o[:,i]]} for i in idx],'detections':[{'classId':a,'score':b,'box':c} for a,b,c in r]},open(S+'reference.json','w'))
print(r)
