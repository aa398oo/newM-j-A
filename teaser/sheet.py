
from PIL import Image, ImageDraw
import os
d = r"C:\Users\as150\Downloads\适配项目\android\teaser\stills"
names = sorted([n for n in os.listdir(d) if n.startswith("t0") or n.startswith("t1")])
names = [n for n in names if n.endswith(".png")]
W,H = 640,360
cols = 2
rows = (len(names)+1)//2
sheet = Image.new("RGB",(W*cols,H*rows),(0,0,0))
for i,n in enumerate(names):
    im = Image.open(os.path.join(d,n)).convert("RGB").resize((W,int(H*0.5625*1.7778)), Image.LANCZOS)
    im = im.resize((W,H), Image.LANCZOS)
    sheet.paste(im,((i%cols)*W,(i//cols)*H))
    ImageDraw.Draw(sheet).text(((i%cols)*W+6,(i//cols)*H+4), n, fill=(255,255,0))
sheet.save(os.path.join(d,"_sheet.png"))
print("sheet", len(names))
