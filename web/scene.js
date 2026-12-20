// Original pixel landscape. Paint once at a fixed resolution, including
// transparent reflections and the warm light from the cabin windows.
export function landscape(canvas) {
  const c = canvas.getContext('2d');
  if (!c) return;
  let seed = 108;
  const rnd = () => (seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0) / 4294967296;
  const box = (x, y, w, h, color) => {
    c.fillStyle = color;
    c.fillRect(Math.floor(x), Math.floor(y), Math.floor(w), Math.floor(h));
  };
  const sky = c.createLinearGradient(0, 0, 0, 98);
  ['#484898','#8566bd','#e68bb0','#ffbd93','#ffdc9b'].forEach((col,i) => sky.addColorStop(i/4,col));
  box(0,0,510,108,sky);
  for(let i=0;i<96;i++) box(rnd()*510,rnd()*32,1,1,'#ffffff83');
  for(let i=0;i<30;i++) {
    const x = rnd()*510, y = 5+rnd()*38;
    for(let j=0;j<7;j++) box(x+rnd()*45,y-2*Math.floor(rnd()*3),5+rnd()*27,2,'#ffb4c838');
    box(x+6,y+2,26,1,'#ffe0b861');
  }
  const sun = 354;
  for(let size=44;size>=10;size-=4) box(sun-size,44-size,size*2,size*2,'#ffb5650c');
  box(sun-9,35,18,18,'#ffedb2');
  box(sun-7,37,14,14,'#fff9d5');
  box(345,46,28,1,'#ffbe8db5');
  function pine(x,y,h,shade,light) {
    box(x-1,y-h,2,h,shade);
    for(let k=0;k<4;k++) {
      const w = Math.ceil(h*(.06+k*.047)), start = y-h+k*h*.17;
      for(let a=0;a<3;a++) {
        const r = Math.floor(w*(a+1)/3);
        box(x-r,start+a*h*.07,2*r+1,Math.ceil(h*.09),shade);
        box(x-r,start+a*h*.07,1+r,Math.max(1,h*.055),light);
      }
    }
  }
  for(let layer=0; layer<3; layer++) {
    const colors=['#a4649c','#714d92','#493f80'];
    for(let x=0;x<510;x+=3) {
      const ridge = Math.sin(x*.056+layer*1.5)*7+Math.sin(x*.14+layer*4)*2;
      const h = Math.floor((46+layer*10+ridge+18*Math.exp(-(((x-sun)/28)**2))+rnd()*3)/2)*2;
      box(x,h,3,90-h,colors[layer]);
      if(layer && rnd()<.56) pine(x,h+3,5+rnd()*8,colors[layer],colors[layer]);
    }
  }
  box(0,78,510,30,'#6356aa');
  for(let i=0;i<530;i++){
    const x = 190+rnd()*320;
    box(x,78+rnd()*30,2+rnd()*12,1,Math.abs(x-sun)<rnd()*24?'#ffb29b':'#ab8bd370');
  }
  function cliff(x,y,w) {
    box(x,y,w,108-y,'#2a264f');
    for(let i=0;i<w;i+=4) {
      box(x+i,y,4,rnd()*14+4,'#4c3462');
      box(x+i,y,4,3+rnd()*3,'#466281');
      box(x+i,y,4,rnd()*2+1,'#87a58d');
    }
    for(let n=0;n<w;n++)box(x+rnd()*w,y+6+rnd()*21,2,2,'#57407366');
  }
  for(let x=175;x<328;x+=9) {
    const y=64+Math.floor((x-175)/23)*4;
    cliff(x,y,9);
    if(x<310)pine(x,y+1,14+rnd()*33,'#282759','#393470');
  }
  for(let x=385;x<510;x+=6) {
    const y=75+Math.max(0,Math.floor((414-x)/7))*4;
    cliff(x,y,6);
    if(x>450 || x<415)pine(x,y,22+rnd()*32,'#26214e','#45316a');
  }
  // Stepped roof, exposed beams, chimney and lit gable.
  const wood='#563457', trim='#281e43';
  box(414,51,48,24,wood);
  for(let y=51;y<75;y+=4)box(414,y,48,1,'#351e45');
  box(447,26,5,14,trim);
  box(446,25,7,2,'#805273');
  for(let k=0;k<5;k++)box(448+k*3,20-k*4,5+k,4,'#f8bad65e');
  for(let i=0;i<9;i++){
    box(425-i*2,34+i*2,24+4*i,3,'#302549');
    box(425-i*2,34+i*2,24+4*i,1,'#684066');
    box(425-i*2,34+i*2,2+i*4,3,'#c66a68');
    box(426-i*2,36+i*2,4*i,2,wood);
  }
  for(const x of [414,435,454,460])box(x,52,2,23,trim);
  box(451,51,15,3,trim);
  box(409,52,44,2,trim);
  box(423,60,8,15,trim);
  box(424,61,6,14,'#c86952');
  box(425,62,4,6,'#ffdb8c');
  for(const [x,y] of [[423,45],[439,58],[449,58]]) {
    box(x-2,y-2,10,11,trim);
    box(x,y,6,7,'#ffb353');
    box(x,y+3,6,4,'#ffec96');
    box(x+2,y,1,7,'#ae4e49');
    box(x,y+3,6,1,'#ad5543');
    for(let i=4;i<11;i+=2)box(x+3-i,y+3-i,2*i,2*i,'#ffb14a0d');
  }
  for(const [x,y,h] of [[405,81,35],[472,83,49],[493,87,74],[508,85,61],[286,91,60],[265,91,84]])pine(x,y,h,'#171733','#2b2454');
  for(let x=410;x<510;x+=10) {
    const y=106-4*Math.floor((x-410)/11);
    box(x,y,10,108-y,'#17172f');
    box(x,y,10,2,'#393463');
    for(let j=0;j<4;j++)box(x+j*2,y-rnd()*4,1,5,'#211c40');
  }
  for(let i=0;i<36;i++)box(372+rnd()*138,66+rnd()*40,1,1,'#ffce80');
}
