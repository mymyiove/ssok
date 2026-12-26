# Poly Haven(CC0) 재질을 주차장 치수로 가공한다: 벽 5.42 x 2.75 m(아래 1.02 m 는 회녹색 페인트 + 노란 띠) · 천장 · 바닥 얼룩.
# 쓰는 법: concrete_wall_008 · concrete_layers_02 · aerial_asphalt_01 의 diff, concrete_wall_008 · concrete_layers_02 · asphalt_04 의 nor_gl(2k jpg)을 받은 폴더에서 python3 bake.py <site/preview/3d>
import numpy as np, sys
from PIL import Image, ImageFilter
out=sys.argv[1]; rng=np.random.default_rng(7)
def L(f,s): return np.asarray(Image.open(f).convert('RGB').resize(s,Image.LANCZOS),np.float32)/255
def noise(h,w,cells,seed):   # 가로로 이어지는 부드러운 얼룩
    r=np.random.default_rng(seed); a=np.zeros((h,w),np.float32); amp=1
    for k in range(4):
        cy,cx=cells[0]*2**k,cells[1]*2**k; g=r.random((cy+1,cx)).astype(np.float32); g=np.concatenate([g,g[:,:1]],1)
        a+=amp*np.asarray(Image.fromarray(g).resize((w,h),Image.BICUBIC)); amp*=.5
    return (a-a.min())/(a.max()-a.min())
W,H=2048,1040; t=L('concrete_wall_008_diff.jpg',(1024,1024)); t=np.concatenate([t,t],1); t=np.concatenate([t,t],0)[:H]
g=t.mean(2); d=g/ (np.asarray(Image.fromarray((g*255).astype('uint8')).filter(ImageFilter.GaussianBlur(60)),np.float32)/255)   # 결만
y=(1-np.arange(H)/H)[:,None]*2.75
n1=noise(H,W,(3,6),1); n2=noise(H,W,(8,16),2); fine=noise(H,W,(60,120),3)
white=np.array([.80,.795,.765]); green=np.array([.43,.50,.455]); yel=np.array([.80,.60,.12])
edge=1.02+.012*(n2-.5); col=np.where((y<edge)[...,None],green,white); band=(y>.90+.01*(n2-.5))&(y<edge); col=np.where(band[...,None],yel,col)
chip=((fine*.6+n2*.4)>.70)&(y<1.02); conc=np.array([.56,.555,.53]); m=np.asarray(Image.fromarray((chip*255).astype('uint8')).filter(ImageFilter.GaussianBlur(.8)),np.float32)[...,None]/255
col=col*(1-m*.75)+conc*m*.75
img=col*np.clip(d,.35,1.25)[...,None]**1.5
img*=(.86+.2*n1)[...,None]
s=np.zeros((H,W),np.float32)   # 물 자국: 이음매와 위쪽에서 흘러내림
for _ in range(26):
    x=int(rng.integers(0,W)); w=rng.uniform(3,26); top=2.9 if rng.random()<.6 else 1.955; ln=rng.uniform(.4,1.9); a=rng.uniform(.08,.26)
    xs=np.abs((np.arange(W)-x+W/2)%W-W/2+6*np.sin(np.arange(1)))[None]; f=np.clip((y-(top-ln))/ln,0,1)*np.clip((top-y)/.05,0,1); s+=a*np.exp(-(xs/w)**2)*f*(.55+.6*fine)
img=img*(1-s[...,None]*np.array([.72,.80,.95]))
dirt=np.exp(-y/.16)*(.35+.55*n2)+np.exp(-(2.75-y)/.12)*.35*n1; img*= (1-np.clip(dirt,0,.75)[...,None]*np.array([.85,.9,1]))
sc=Image.new('L',(W,H),0)   # 범퍼에 긁힌 자국
from PIL import ImageDraw
D=ImageDraw.Draw(sc)
for _ in range(34): x=rng.integers(0,W-300); z=rng.uniform(.25,.7); yy=int((1-z/2.75)*H); ln=rng.integers(30,260); D.line([(x,yy),(x+ln,yy+rng.integers(-5,6))],fill=int(rng.integers(40,150)),width=int(rng.integers(1,4)))
q=np.asarray(sc.filter(ImageFilter.GaussianBlur(.9)),np.float32)[...,None]/255; img=img*(1-q*.6)
Image.fromarray((np.clip(img,0,1)*255).astype('uint8')).save(out+'/t_wall2.webp',quality=80,method=6)
nn=L('concrete_wall_008_nor_gl.jpg',(512,512)); nn=np.concatenate([nn,nn],1); nn=np.concatenate([nn,nn],0)[:520]; Image.fromarray((nn*255).astype('uint8')).save(out+'/n_wall2.webp',quality=82,method=6)
c=L('concrete_layers_02_diff.jpg',(1024,1024)); Image.fromarray((np.clip(c*1.12,0,1)*255).astype('uint8')).save(out+'/t_ceil2.webp',quality=74,method=6)
Image.open('concrete_layers_02_nor_gl.jpg').resize((512,512),Image.LANCZOS).save(out+'/n_ceil2.webp',quality=80,method=6)
a=L('aerial_asphalt_01_diff.jpg',(1024,1024)).mean(2); b=np.asarray(Image.fromarray((np.tile(a,(3,3))*255).astype('uint8')).filter(ImageFilter.GaussianBlur(170)),np.float32)[1024:2048,1024:2048]/255
Image.fromarray((np.clip(.5*a/b,0,1)*255).astype('uint8')).save(out+'/t_grime.webp',quality=78,method=6)
Image.open('asphalt_04_nor_gl.jpg').resize((1024,1024),Image.LANCZOS).save(out+'/n_asphalt.webp',quality=72,method=6)
