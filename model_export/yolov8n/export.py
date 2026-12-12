import os; os.environ['YOLO_AUTOINSTALL']='false'
import sys,json,glob,hashlib,numpy as np,torch,onnx,onnxruntime as ort,cv2,ultralytics
from ultralytics import YOLO
S=sys.argv[1]+'/export/'; print('ultralytics',ultralytics.__version__,'torch',torch.__version__)
p=YOLO(S+'meridyen_yolov8n.pt').export(format='onnx',imgsz=640,opset=17,simplify=False,dynamic=False,half=False,nms=False,device='cpu')
m=onnx.load(p); onnx.checker.check_model(m)
s=ort.InferenceSession(p,providers=['CPUExecutionProvider'])
print('in',[(i.name,i.shape,i.type) for i in s.get_inputs()],'out',[(o.name,o.shape,o.type) for o in s.get_outputs()])
net=YOLO(S+'meridyen_yolov8n.pt').model.float().eval().fuse()
D='C:/dev/Meridyen_Training/dataset/'; names=['cop','masa','sandalye']
def pre(f): 
    im=cv2.resize(cv2.imread(f),(640,640),interpolation=cv2.INTER_LINEAR); return im,(im[:,:,::-1].transpose(2,0,1)[None]/255.).astype(np.float32)
mx=0
for f in sorted(glob.glob(D+'test/images/*')):
    im,x=pre(f); o=s.run(None,{s.get_inputs()[0].name:x})[0]
    with torch.no_grad(): t=net(torch.from_numpy(x)); t=(t[0] if isinstance(t,(tuple,list)) else t).numpy()
    mx=max(mx,float(abs(o-t).max())); sc=o[0,4:].max(1); print(os.path.basename(f)[:40],dict(zip(names,sc.round(2))))
print('ONNX/PyTorch max abs diff',mx,'size',os.path.getsize(p))
