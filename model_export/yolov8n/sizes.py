import os; os.environ['YOLO_AUTOINSTALL']='false'
import sys,glob,shutil,numpy as np,cv2,onnxruntime as ort
from ultralytics import YOLO
S=sys.argv[1]+'/export/'; D='C:/dev/Meridyen_Training/dataset/'
def iou(a,b):
    w=max(0,min(a[2],b[2])-max(a[0],b[0]));h=max(0,min(a[3],b[3])-max(a[1],b[1]));i=w*h
    return i/((a[2]-a[0])*(a[3]-a[1])+(b[2]-b[0])*(b[3]-b[1])-i+1e-9)
fs=glob.glob(D+'test/images/*')+glob.glob(D+'valid/images/*'); out=[]
for z in (640,512,480,416,320):
    d=f'{S}bench_{z}.onnx'
    if z==640: shutil.copy(S+'meridyen_yolov8n.onnx',d)
    else:
        p=f'{S}tmp{z}.pt'; shutil.copy(S+'meridyen_yolov8n.pt',p); shutil.move(YOLO(p).export(format='onnx',imgsz=z,opset=17,simplify=False,device='cpu',verbose=False),d)
    s=ort.InferenceSession(d,providers=['CPUExecutionProvider']); R=[[0,0,0] for _ in range(3)]
    for f in fs:
        x=(cv2.resize(cv2.imread(f),(z,z))[:,:,::-1].transpose(2,0,1)[None]/255.).astype(np.float32); o=s.run(None,{'images':x})[0][0]
        gt=[]
        for l in open(f.replace('images','labels').rsplit('.',1)[0]+'.txt'):
            v=list(map(float,l.split()))
            if len(v)==5: gt.append((int(v[0]),[v[1]-v[3]/2,v[2]-v[4]/2,v[1]+v[3]/2,v[2]+v[4]/2]))
            elif len(v)>5: gt.append((int(v[0]),[min(v[1::2]),min(v[2::2]),max(v[1::2]),max(v[2::2])]))
        k=o[4:].argmax(0);sc=o[4:].max(0);r=[]
        for i in np.argsort(-sc):
            if sc[i]<.55: break
            cx,cy,w,h=o[:4,i]/z;b=[cx-w/2,cy-h/2,cx+w/2,cy+h/2]
            if all(q[0]!=k[i] or iou(q[1],b)<=.45 for q in r): r.append((k[i],b))
        for c,b in r:
            m=max((g for g in gt if g[0]==c),key=lambda g:iou(g[1],b),default=None)
            if m and iou(m[1],b)>=.5: gt.remove(m);R[c][0]+=1
            else: R[c][1]+=1
        for g in gt: R[g[0]][2]+=1
    t=[sum(a[i] for a in R) for i in range(3)]; out.append((z,R,'P %.2f R %.2f'%(t[0]/(t[0]+t[1]),t[0]/(t[0]+t[2]))))
for o in out: print('SIZE',*o)
