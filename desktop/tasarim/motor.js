const TAU=Math.PI*2
/* Android uygulamasının renkleri: koyu ve açık */
const TEMA={koyu:{BLUE:'#4da3ff',PALE:'#bfe4ff',INK:'#eaf3ff',MUTE:'#93a4bd',bg:'#060b16',card:'#0e1626',glass:'#a0c8ff0d',edge:'#a0c8ff1f',bar:'#0b1322',sec:'#c3d2e8',menu:'#131f36f7',on:'#4da3ff29',glow:.13},
acik:{BLUE:'#2f7fe0',PALE:'#2467bd',INK:'#0a1426',MUTE:'#55657e',bg:'#f4f8ff',card:'#ffffff',glass:'#143c780d',edge:'#143c7820',bar:'#e8effa',sec:'#3d4d66',menu:'#fffffff7',on:'#2f7fe024',glow:.16}}
let K=TEMA.koyu,{BLUE,PALE,INK,MUTE}=K
const tema=n=>{K=TEMA[n]||TEMA.koyu;({BLUE,PALE,INK,MUTE}=K)}
const DROP=new Path2D('M20 2C17 7 6 15 6 24a14 14 0 0 0 28 0C34 15 23 7 20 2Z'),ARROWS=new Path2D('M13 23a7.2 7.2 0 0 1 12-5l2 2m0-5v5h-5 M27 25a7.2 7.2 0 0 1-12 5l-2-2m0 5v-5h5')
const IC={near:'M2 9q10-9 20 0M6 13q6-6 12 0M10 17q2-2 4 0M12 20h.1',flow:'M7 4v16M3 16l4 4 4-4M17 20V4M13 8l4-4 4 4',past:'M3 4v6h6M3 10a9 9 0 1 1 1 7M12 8v5l3 2',gear:'M3 7h4m4 0h10M3 17h10m4 0h4M7 7a2 2 0 1 0 4 0 2 2 0 1 0-4 0M13 17a2 2 0 1 0 4 0 2 2 0 1 0-4 0',phone:'M8 2h8q2 0 2 2v16q0 2-2 2H8q-2 0-2-2V4q0-2 2-2M11 18h2',tab:'M5 3h14q2 0 2 2v14q0 2-2 2H5q-2 0-2-2V5q0-2 2-2M11 18h2',lap:'M5 5h14v11H5ZM2 20h20',folder:'M3 7Q3 5 5 5H9L12 8H19Q21 8 21 10V17Q21 19 19 19H5Q3 19 3 17Z',wifi:'M2 9q10-9 20 0M6 13q6-6 12 0M10 17q2-2 4 0',search:'M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 1 0 0-13M15.5 15.5 21 21',up:'M6 15l6-6 6 6',tick:'M5 12l5 5 9-10',vol:'M4 9v6h4l5 4V5L8 9ZM17 9q2 3 0 6',bat:'M2 8h17v8H2ZM22 11v2',eye:'M2 12q10-14 20 0q-10 14-20 0M12 9.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5',down:'M7 10l5 5 5-5',send:'M6 18 18 6M9 6h9v9',take:'M18 6 6 18M6 9v9h9',edit:'M4 20h4L19 9l-4-4L4 16ZM13 7l4 4',inbox:'M4 13l2-8h12l2 8v6H4ZM4 13h5l1 3h4l1-3h5',phones:'M5 3h7q2 0 2 2v14q0 2-2 2H5q-2 0-2-2V5q0-2 2-2M8 18h1M17 9q2 3 0 6M20 7q3 5 0 10',drop:'M12 2.5C10.500 5.500 4.500 9.500 4.500 14.500a7.500 7.500 0 0 0 15 0C19.500 9.500 13.500 5.500 12 2.500Z',qr:'M4 4h6v6H4ZM14 4h6v6h-6ZM4 14h6v6H4ZM14 14h2v2h-2ZM18 18h2v2h-2Z',globe:'M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18M3 12h18M12 3q6 9 0 18q-6-9 0-18',photo:'M3 4h18v16H3ZM3 17l6-6 4 4 3-3 5 5',play:'M4 5h16v14H4ZM10 9l5 3-5 3Z',doc:'M6 3h9l4 4v14H6ZM9 12h7M9 16h5',apps:'M4 4h7v7H4ZM13 4h7v7h-7ZM4 13h7v7H4ZM13 13h7v7h-7Z'}
for(const k in IC)IC[k]=new Path2D(IC[k])
const clamp=x=>Math.max(0,Math.min(1,x)),mix=(a,b,t)=>a+(b-a)*t,lin=(x,a,b)=>clamp((x-a)/(b-a))
const ease=(x,a=0,b=1)=>{const u=clamp((x-a)/(b-a));return u*u*(3-2*u)}
const out=(x,a,b)=>1-Math.pow(1-lin(x,a,b),4)
const spring=x=>x<=0?0:1-Math.exp(-6*x)*Math.cos(8*x)
let c
const keep=f=>{c.save();f();c.restore()}
const dot=(x,y,r,k)=>{c.fillStyle=k;c.beginPath();c.arc(x,y,Math.max(0,r),0,TAU);c.fill()}
const box=(x,y,w,h,r,k)=>{c.beginPath();c.roundRect(x,y,Math.max(0,w),Math.max(0,h),r);c.fillStyle=k;c.fill()}
const line=(x,y,w,h,r,k,z=1)=>{c.beginPath();c.roundRect(x,y,w,h,r);c.strokeStyle=k;c.lineWidth=z;c.stroke()}
const text=(s,x,y,z=14,k=INK,w=500,al='left',f='Inter')=>{c.fillStyle=k;c.font=`${w} ${z}px ${f},system-ui,sans-serif`;c.textAlign=al;c.textBaseline='middle';c.fillText(s,x,y)}
const head=(s,x,y,z,k=INK,al='left')=>text(s,x,y,z,k,800,al,'Manrope')
const icon=(n,x,y,s,k,z=1.8)=>keep(()=>{c.translate(x-s/2,y-s/2);c.scale(s/24,s/24);c.strokeStyle=k;c.lineWidth=z;c.lineCap=c.lineJoin='round';c.stroke(IC[n])})
const glow=(x,y,r,k,a)=>{if(a<=.005||r<=0)return;keep(()=>{const g=c.createRadialGradient(x,y,0,x,y,r);g.addColorStop(0,k);g.addColorStop(1,k+'00');c.globalAlpha*=Math.min(1,a);c.fillStyle=g;c.fillRect(x-r,y-r,2*r,2*r)})}
const inDrop=(x,y,s,f)=>keep(()=>{c.translate(x,y);c.scale(s/36,s/36);c.translate(-20,-20);c.lineCap=c.lineJoin='round';f()})
const logo=(x,y,s,k,turn=0,a=1,z=2.6)=>keep(()=>{c.globalAlpha*=a;inDrop(x,y,s,()=>{c.strokeStyle=k;c.lineWidth=z;c.stroke(DROP);c.translate(20,24);c.rotate(turn);c.translate(-20,-24);c.stroke(ARROWS)})})
const badge=(x,y,s,turn=0)=>{const g=c.createLinearGradient(0,y-s/2,0,y+s/2);g.addColorStop(0,'#6fb8ff');g.addColorStop(1,'#2f86ee');box(x-s/2,y-s/2,s,s,s*.24,g);logo(x,y,s*.64,'#04101f',turn)}
/* Dolan damla: seviye 0-1 */
function tank(x,y,s,level,t){glow(x,y+s*.1,s,BLUE,.35);inDrop(x,y,s,()=>{c.fillStyle='#0a2140';c.fill(DROP)
 keep(()=>{c.clip(DROP);const top=39-38*level,g=c.createLinearGradient(0,2,0,38);g.addColorStop(0,'#a9dcff');g.addColorStop(.5,'#4da3ff');g.addColorStop(1,'#1c5fc4');for(const [q,al] of [[1.6,.45],[0,1]]){c.globalAlpha=al;c.fillStyle=g;c.beginPath();c.moveTo(0,41);for(let i=0;i<=40;i+=2)c.lineTo(i,top-q+Math.sin(i*.32+t*4+q)*1.1);c.lineTo(40,41);c.fill()}})
 c.strokeStyle='#cbeaff';c.lineWidth=1.6;c.stroke(DROP)})}
const HUES=['#ffb07a','#8f86ff','#4fd0a4','#ff86ab','#ffd36b','#63bbff']
/* 0 fotoğraf, 1 video, 2 belge, 3 müzik */
function tile(i,x,y,s,a=1,rot=0){if(a<=.01||s<=.5)return;keep(()=>{c.globalAlpha*=a;c.translate(x,y);c.rotate(rot);c.scale(s/24,s/24);box(-12,-11,24,24,6,'#0208149c');box(-12,-12,24,24,6,HUES[[0,1,5,3][i]]);c.fillStyle=c.strokeStyle='#08182e';c.lineWidth=2;c.lineCap=c.lineJoin='round';c.beginPath()
 if(i===0){c.moveTo(-8,7);c.lineTo(-2,-2);c.lineTo(2,3);c.lineTo(4,1);c.lineTo(8,7);c.fill();dot(4,-5,2.2,'#08182e')}
 if(i===1){c.moveTo(-4,-6);c.lineTo(6,0);c.lineTo(-4,6);c.fill()}
 if(i===2){for(const q of [-5,0,5]){c.moveTo(-6,q);c.lineTo(q===5?1:6,q)}c.stroke()}
 if(i===3){c.moveTo(-3,5);c.lineTo(-3,-6);c.lineTo(6,-8);c.lineTo(6,3);c.stroke();dot(-5,5,2.6,'#08182e');dot(4,3,2.6,'#08182e')}})}
const shade=(x,y,w,h,r,a=1)=>keep(()=>{if(K===TEMA.acik)a*=.62;for(let i=14;i>0;i--){c.globalAlpha=.034*a;box(x-i*2.6,y-i*1.6+12,w+i*5.2,h+i*4.4,r+i*2.6,'#000814')}})
function mouse(os,x,y,press=0){keep(()=>{c.translate(x,y);const s=1.25-.14*press;c.scale(s,s);c.beginPath();[[0,0],[0,17],[4.2,13.2],[7,19.6],[9.8,18.4],[7,12.2],[12.6,12.2]].forEach((p,i)=>i?c.lineTo(...p):c.moveTo(...p));c.closePath();c.lineJoin='round';const m=os==='mac';c.lineWidth=2.6;c.strokeStyle=m?'#fff':'#0a1220';c.stroke();c.fillStyle=m?'#0a0f18':'#fff';c.fill()});if(press>.05)keep(()=>{c.globalAlpha=press*.7;c.strokeStyle='#fff';c.lineWidth=1.5;c.beginPath();c.arc(x,y,20-8*press,0,TAU);c.stroke()})}

/* ---------- masaüstü ---------- */
const W=1280,H=800
const TRAY={win:[1096,776],mac:[1040,14],linux:[1152,15]}
const APP={win:[676,776],mac:[670,752],linux:[670.6,752]}
function wall(os,t){
 const g=c.createLinearGradient(0,0,W*.6,H),P={win:['#0a3f86','#0b2352','#071129'],mac:['#5b3f8f','#8a4a7c','#15193f'],linux:['#0f5c63','#123c56','#0a1a30']}[os]
 P.forEach((k,i)=>g.addColorStop(i/2,k));c.fillStyle=g;c.fillRect(0,0,W,H)
 const Q={win:['#2f8bff','#5cc1ff','#1550b5'],mac:['#ff9a76','#c86aa8','#5a4bb8'],linux:['#39b8a6','#2b8fb0','#1d4f86']}[os]
 for(let i=0;i<5;i++)keep(()=>{const y=250+i*118;c.globalAlpha=.17+.05*i;const q=c.createLinearGradient(0,y-80,W,y+200);q.addColorStop(0,Q[i%3]);q.addColorStop(1,Q[(i+1)%3]+'22');c.fillStyle=q;c.beginPath();c.moveTo(0,H);c.lineTo(0,y+50);
  if(os==='linux'){for(let k=0;k<=8;k++)c.lineTo(k*160,y+(k*(i+2)*53%130)-40)}else c.bezierCurveTo(W*.28,y-170+i*30+8*Math.sin(t*.25+i),W*.55,y+190-8*Math.sin(t*.2+i),W,y-70+i*8)
  c.lineTo(W,H);c.fill()})
}
function bars(os,t,o={}){
 const hot=o.hot||0,[tx,ty]=TRAY[os],clock='14:32'
 if(os==='win'){c.fillStyle='#101a2df2';c.fillRect(0,752,W,48);c.fillStyle='#ffffff14';c.fillRect(0,752,W,1)
  for(let i=0;i<4;i++)box(520+i%2*11,765.5+(i>>1)*11,9.5,9.5,2,'#7cc0ff');box(556,762,64,28,14,'#ffffff12');icon('search',572,776,15,'#cfe0f5');box(630,763,26,26,6,'#ffd36b');icon('folder',643,776,17,'#5a3b00',2)
  badge(676,776,27);box(669,794,14,3,1.5,BLUE);if(o.ring!=null)ring(676,776,19,o.ring);box(698,763,26,26,6,'#ff86ab');box(732,763,26,26,6,'#8f86ff')
  if(hot)box(tx-15,ty-16,30,32,6,`rgba(255,255,255,${.14*hot})`);icon('up',1066,776,15,'#cfe0f5');logo(tx,ty,19,'#fff',o.turn||0,1,3.4);icon('wifi',1126,776,16,'#fff');icon('vol',1152,776,16,'#fff');text(clock,1262,767,12.5,'#fff',500,'right');text('24.12.2026',1262,784,12.5,'#fff',400,'right')}
 if(os==='mac'){c.fillStyle='#140f2ab8';c.fillRect(0,0,W,28);head('Androp',22,14.5,13.5,'#fff');['Dosya','Düzen','Görüntü','Pencere','Yardım'].reduce((x,s)=>{text(s,x,14.5,13,'#fff');return x+c.measureText(s).width+20},94)
  if(hot)box(tx-15,3,30,22,5,`rgba(255,255,255,${.24*hot})`);logo(tx,ty,18,'#fff',o.turn||0,1,3.4);icon('bat',1076,14,18,'#fff');icon('wifi',1108,14,16,'#fff');text('24 Ara Per '+clock,1262,14.5,13,'#fff',500,'right')
  box(452,718,376,68,20,'#ffffff30');line(452,718,376,68,20,'#ffffff3a');['#63bbff','#4fd0a4','#ffd36b',0,'#ff86ab','#8f86ff'].forEach((k,i)=>{const x=487+i*61;if(k){box(x-23,729,46,46,11,k);dot(x,752,9,'#ffffffb0')}else{badge(670,752,46);dot(670,781,2,'#fff')}})
  if(o.ring!=null)ring(670,752,32,o.ring)}
 if(os==='linux'){c.fillStyle='#04070d';c.fillRect(0,0,W,30);box(14,11,30,8,4,'#fff');dot(56,15,4,'#ffffff70');dot(70,15,4,'#ffffff70');text('24 Ara  '+clock,640,15.5,13,'#fff',700,'center')
  if(hot)box(tx-16,3,32,24,12,`rgba(255,255,255,${.22*hot})`);logo(tx,ty,18,'#fff',o.turn||0,1,3.4);icon('wifi',1188,15,16,'#fff');icon('vol',1214,15,16,'#fff');icon('bat',1242,15,18,'#fff')
  if(o.dash!==0){box(512,722,256,60,22,'#0a1220d8');['#ffd36b','#63bbff',0,'#4fd0a4'].forEach((k,i)=>{const x=548+i*61.3;if(k){box(x-20,732,40,40,11,k);dot(x,752,8,'#ffffffb0')}else badge(x,752,40)});if(o.ring!=null)ring(670.6,752,28,o.ring)}}
}
const spot=os=>APP[os]
const ring=(x,y,r,f)=>keep(()=>{c.lineCap='round';c.lineWidth=3;c.strokeStyle='#ffffff30';c.beginPath();c.arc(x,y,r,0,TAU);c.stroke();c.strokeStyle='#9bd4ff';c.beginPath();c.arc(x,y,r,-TAU/4,-TAU/4+TAU*clamp(f));c.stroke()})
/* Pencere çerçevesi: düğmeler ve malzeme sisteme göre */
function frame(os,x,y,w,h,name,body,side=0,mine=true){
 const r=os==='win'?8:12,bg=K.bg;shade(x,y,w,h,r)
 keep(()=>{c.beginPath();c.roundRect(x,y,w,h,r);c.clip();c.fillStyle=bg;c.fillRect(x,y,w,h)
  if(side){c.fillStyle=K.bar;c.fillRect(x,y,side,h)}
  if(os!=='mac'){c.fillStyle=os==='win'?K.bg:K.bar;c.fillRect(x,y,w,46);c.fillStyle=K.edge;if(os==='linux')c.fillRect(x,y+45,w,1)}
  body()
  if(os==='win'){if(mine)logo(x+22,y+23,20,BLUE);head(name,x+(mine?40:18),y+23.5,14);c.strokeStyle=INK;c.lineWidth=1.2;const q=x+w-23,b=y+23;c.beginPath();c.moveTo(q-5,b-5);c.lineTo(q+5,b+5);c.moveTo(q+5,b-5);c.lineTo(q-5,b+5);c.moveTo(q-97,b);c.lineTo(q-87,b);c.stroke();line(q-51,b-5,10,10,2,INK,1.2)}
  if(os==='mac'){['#ff6b5f','#ffc24b','#45cc5b'].forEach((k,i)=>dot(x+22+i*20,y+23,6,k));if(!side)head(name,x+w/2,y+23,14,INK,'center')}
  if(os==='linux'){head(name,x+w/2,y+23,14,INK,'center');dot(x+w-24,y+23,12,K.edge);c.strokeStyle=INK;c.lineWidth=1.5;c.beginPath();c.moveTo(x+w-28,y+19);c.lineTo(x+w-20,y+27);c.moveTo(x+w-20,y+19);c.lineTo(x+w-28,y+27);c.stroke()}})
 line(x+.5,y+.5,w-1,h-1,r,K.edge)
}
/* ---------- Androp ana penceresi ---------- */
const WW=980,WH=620
const pool=w=>[w.x+382,w.y+334]
/*ORGU*/
// Adın harflerinden bir kez nokta örnekle.
function harfler(n){
 const g=document.createElement('canvas').getContext('2d'),pts=[]
 g.font='600 14px Inter,system-ui,sans-serif';g.textAlign='center';g.textBaseline='middle';g.fillText(n,80,12)
 const v=g.getImageData(0,0,160,24).data
 for(let x=0;x<160;x+=2)for(let y=0;y<24;y+=2)if(v[(160*y+x)*4+3]>72)pts.push([x-80,y-12])
 return pts
}
const DEV=[['Ece’nin telefonu','#ffd3ab',144,-106],['Salon tableti','#c6ceff',-149,-92],['Mert’in dizüstü','#8fc3ff',-55,147]].map(([n,color,x,y],i)=>({n,color,x,y,i,pts:harfler(n)}))
function weave(i,a){
 const b=TAU*i/96+(i%2?a:-a),r=100+30*Math.sin(3*b+a*2+Math.PI*(i%2))+12*Math.cos(i*41+a)
 return [r*Math.cos(b),r*Math.sin(b)]
}
function drift(d,t){
 const a=TAU*t/4
 return [d.x+8*Math.cos(a),d.y+5*Math.sin(a+d.i)]
}
function orgu(cx,cy,k,t,o={}){
 const a=t*TAU/8,spots=DEV.map(d=>drift(d,t)),[X,Y,f]=o.pull||[cx,cy,0]
 glow(cx,cy,158*k,BLUE,K.glow)
 keep(()=>{
  c.translate(cx,cy);c.scale(k,k)
  const base=c.globalAlpha
  for(let i=0;i<96;i++){
   let [x,y]=weave(i,a),r=1.1+i%5*.46,alpha=.52+.31*Math.sin(i*23+a*2)
   const curl=(u,v,s)=>{
    const dx=x-u,dy=y-v,g=s*ease(75-Math.hypot(dx,dy),0,45)
    if(!g)return
    const b=1.1*g,z=1-.34*g
    x=u+z*(dx*Math.cos(b)-dy*Math.sin(b));y=v+z*(dx*Math.sin(b)+dy*Math.cos(b))
   }
   spots.forEach(([u,v],j)=>curl(u/k,v/k,o.show?o.show[j]:1))
   if(f){
    const u=(X-cx)/k,v=(Y-cy)/k,g=f*(o.focus??1)*(.35+.275*(1+Math.sin(i*13-a*4)))
    curl(u,v,f);x=mix(x,u,g);y=mix(y,v,g)
   }
   const j=(i>>1)%6,p=o.show?.[j]
   if(j<spots.length&&p<1){
    const q=ease(p,0,.75)*(1-ease(p,.8,.85))
    x=mix(x,spots[j][0]/k,q);y=mix(y,spots[j][1]/k,q);r+=q
    alpha*=1-ease(p,.68,.8)*ease(1-p,0,.15)
   }
   c.globalAlpha=base*alpha;dot(x,y,r,i%11===3?'#59c6ef':BLUE)
  }
 })
 dot(cx,cy,37*k*.86,K.card);c.beginPath();c.arc(cx,cy,37*k*.86,0,TAU);c.strokeStyle=BLUE;c.lineWidth=1.5;c.stroke();logo(cx,cy-1,40,BLUE,a*2)
}
function profile(d,x,y,r,b){
 c.beginPath()
 for(let j=0;j<=72;j++){
  const a=j*TAU/72,z=r*(1+(1.8*Math.sin(3*a-2*b)+.85*Math.cos(5*a+3*b))/24)
  c.lineTo(x+z*Math.cos(a),y+z*Math.sin(a))
 }
 c.fillStyle=d.color;c.fill()
 text(d.n[0],x,y+.04*r,r,'#04101f',800,'center','Manrope')
}
function device(d,cx,cy,t,p,hot,k){
 if(!p)return
 const [x,y]=drift(d,t),a=t*TAU/8,b=2*a+d.i,z=ease(p,.22,1)*(1+.22*hot)
 keep(()=>{
  c.translate(cx+x,cy+y)
  glow(0,0,86,d.color,.55*hot)
  if(p<1)keep(()=>{
   const base=c.globalAlpha*ease(p,0,.17)
   for(let j=0;j<7;j++)for(let l=4;l>=0;l--){
    const e=ease(p-l*.035-j*.03,0,.78),u=TAU*j/7+b+2.6*e,r=58*(1-e)
    c.globalAlpha=base*(l?.42-l*.08:1)
    dot(r*Math.cos(u),r*Math.sin(u),l?(4+5*p)*(1-l*.17):4+6*p,d.color)
   }
  })
  if(z)profile(d,0,0,31*z,b)
  const q=clamp((p-.28)/.72),v=ease(q,.62,.97),h=51+6*hot
  if(q>0&&q<1)keep(()=>{
   c.globalAlpha*=ease(q,0,.17)*(1-v)
   d.pts.forEach(([u,w],j)=>{
    const [m,n]=weave((j*37+d.i*13)%96,a),g=ease(q-j*.002,0,.61)
    dot(mix(m*k-x,u,g),mix(n*k-y,h+w,g),1.15,BLUE)
   })
  })
  c.globalAlpha*=v;c.font='600 14px Inter,system-ui,sans-serif';const en=c.measureText(d.n).width+22;box(-en/2,h-13,en,26,13,K.card+'f0');text(d.n,0,h,14,INK,600,'center')
 })
}
/*ORGU-SON*/
const hap=(cx,y,s,o={})=>{c.font='600 13.5px Inter,system-ui,sans-serif';const w=c.measureText(s).width+(o.icon?74:o.dot?44:30),x=cx-w/2;box(x,y-17,w,34,17,o.on?K.on:K.glass);let q=x+15;if(o.icon){icon(o.icon,x+24,y,18,BLUE);icon('down',x+w-18,y,15,BLUE);q=x+40}if(o.dot){dot(x+18,y,3.5,BLUE);q=x+29}text(s,q,y+.5,13.5,o.on?BLUE:MUTE,o.on?600:500)}
const dugme=(x,y,w,s,i,on)=>{box(x,y,w,52,18,on?BLUE:K.glass);if(!on)line(x,y,w,52,18,K.edge);c.font='600 15.5px Inter,system-ui,sans-serif';const q=c.measureText(s).width,a=x+w/2-(q+27)/2,k=on?'#04101f':INK;icon(i,a+9,y+26,18,k,2);text(s,a+27,y+26.5,15.5,k,600)}
const etiket=(s,x,y)=>keep(()=>{c.letterSpacing='1.4px';text(s,x,y,11.5,MUTE,600)})
const kume=(x,y,w,n,h=62)=>{box(x,y,w,n*h,22,K.glass);line(x,y,w,n*h,22,K.edge);c.fillStyle=K.edge;for(let i=1;i<n;i++)c.fillRect(x+16,y+i*h,w-32,1)}
const salter=(x,y,on)=>{box(x-46,y-13,46,26,13,on?BLUE:K.edge);dot(x-(on?13:33),y,9.5,on?'#04101f':K.card)}
/* Aktarım satırı: Android'deki son aktarımlar */
function satir(x,y,w,i,name,sub,p,done){tile(i,x+31,y+31,32);text(name,x+58,y+(p==null?23:18),14,INK,600);text(sub,x+58,y+(p==null?42:36),12.5,p==null?MUTE:BLUE,p==null?400:600);if(p==null&&done)icon('tick',x+w-24,y+31,17,BLUE,2.2);if(p!=null){box(x+58,y+48,w-76,4,2,K.edge);box(x+58,y+48,Math.max(4,(w-76)*clamp(p)),4,2,BLUE)}}
const MENU=[['drop','Paylaş'],['inbox','Gelen'],['phones','Cihazlar'],['gear','Ayarlar']]
const SON=[[2,'Sunum.pdf','Ece’nin telefonu · 12 MB',null,1],[0,'Bayram fotoğrafları','Salon tableti · 64 dosya',null,1],[1,'Tatil.mp4','Mert’in dizüstü · 412 MB',null,1]]
function main(os,w,t,o={}){
 const {x,y}=w,top=os==='mac'?0:46;frame(os,x,y,WW,WH,os==='mac'?'':'Androp',()=>{
  // Android'deki alt menünün dikey hâli
  const my=y+(os==='mac'?52:62),mh=312,tab=o.tab||0;shade(x+18,my+2,80,mh-16,30,K===TEMA.acik?.1:.35);box(x+16,my,84,mh,30,K.card);line(x+16,my,84,mh,30,K.edge)
  box(x+22,my+6+tab*76,72,70,26,K.on);MENU.forEach(([i,n],k)=>{const a=1-Math.min(1,Math.abs(tab-k)),q=my+6+k*76;for(const [f,z] of [[MUTE,1-a],[BLUE,a]])if(z>.01)keep(()=>{c.globalAlpha*=z;icon(i,x+58,q+27,24,f);if(!k)keep(()=>{c.translate(x+58,q+29);c.scale(.62,.62);c.translate(-20,-24);c.strokeStyle=f;c.lineWidth=2.6;c.lineCap=c.lineJoin='round';c.stroke(ARROWS)});text(n,x+58,q+53,12,f,600,'center')})})
  if(o.page)return o.page(x+124,y+top+16)
  const [cx,cy]=pool(w)
  keep(()=>{c.beginPath();c.roundRect(x+116,y+top+(o.flow||o.over?16:0),532,WH-top-(o.flow||o.over?32:0),24);c.clip()
   if(o.flow)return o.flow(x+382,y+(WH+top)/2)
   orgu(cx,cy,1.36,t,o)
   DEV.forEach((d,i)=>keep(()=>{if(!i)c.globalAlpha*=1-(o.hide||0);device(d,cx,cy,t,o.show?.[i]??1,o.hots?.[i]||0,1.36)}))
   hap(cx,y+top+42,'Herkese görünür · 10 dk',{icon:'eye',on:1});hap(cx,y+WH-40,o.foot||'Dosyaları bir cihaza bırak',{dot:1})
   o.over?.(x+382,y+(WH+top)/2)})
  const rx=x+668,rw=292,ry=y+top+(os==='mac'?30:22);dugme(rx,ry,141,'Gönder','send',1);dugme(rx+151,ry,141,'Teslim al','take')
  box(rx,ry+66,rw,66,22,K.glass);line(rx,ry+66,rw,66,22,K.edge);icon('edit',rx+30,ry+99,21,BLUE);text('Metin, bağlantı ya da pano',rx+56,ry+89,14,INK,600);text('Yaz, yapıştır ve gönder',rx+56,ry+109,12.5,MUTE)
  const L=o.rows||SON;etiket('SON AKTARIMLAR',rx+6,ry+158);kume(rx,ry+174,rw,L.length);L.forEach((q,i)=>satir(rx,ry+174+i*62,rw,...q))
 })
}
function yk_gradient(x,y,u,v,...colors){
 const g=c.createLinearGradient(x,y,u,v)
 colors.forEach((k,i)=>g.addColorStop(i/(colors.length-1),k))
 return g
}
function yk_line(k,w){
 c.strokeStyle=k
 c.lineWidth=w
 c.stroke()
}
function yk_vortex(t,n,hit,renk){
 const spin=t*1.15+n*2+hit*2.6
 for(let j=0;j<12;j++){
  const a=j*TAU/12+spin
  c.beginPath()
  let X,Y
  for(let i=0;i<=68;i++){
   const u=1-Math.abs(i-34)/34,r=5+u*210
   const b=a-u*(6.5+2*n-4*hit)+.18*Math.sin(u*15-t*3+j)
    +(i>34?.33:.02)*Math.sin(u*3.1),x=r*Math.cos(b),y=r*Math.sin(b)
   // Noktaların arası yumuşak eğri
   if(!i||i===34||i===35){c.lineTo(x,y)}else c.quadraticCurveTo(X,Y,(X+x)/2,(Y+y)/2)
   X=x;Y=y
  }
  c.closePath()
  c.fillStyle=renk[j%3?1:0]
  c.fill()
  yk_line(j%3?'#57dfff38':'#acffff90',j%3?.65:1.5)
 }
}
function girdap(cx,cy,span,t,{alpha=1,near:n=1,hit=0,shock=1,pulse=0}={}){
 if(alpha<=0||span<=0)return
 keep(()=>{
 c.translate(cx,cy);c.scale(span/430,span/430);c.globalAlpha*=alpha
 const renk=[0,1].map(j=>yk_gradient(-96,-90,100,110,'#165eff14',j%3?'#138aff76':'#5bdeff95','#344bff21'))
 const clock=t
 glow(0,0,215,'#0f62ea',.2+.24*n+.08*pulse)
 // Dış katman ağır, iç katman hızlı döner; şeritler hep merkeze sarılır.
 keep(()=>{c.globalAlpha*=(.34+.2*n+.1*hit);yk_vortex(clock,n,hit,renk)})
 keep(()=>{c.scale(.62,.62);c.rotate(clock*.75);c.globalAlpha*=.3*n;yk_vortex(clock*1.25+1,n,hit,renk)})
 keep(()=>{
  // Köpük zerreleri sarmal boyunca içeri çekilir.
  for(let i=0;i<110;i++){const u=1-((i*.618+clock*(.09+.05*(i%4)))%1),A=i*2.399+clock*1.15-u*4.6,r=22+205*u;dot(Math.cos(A)*r,Math.sin(A)*r,(i%9?.8:1.7)*Math.sin(Math.PI*Math.min(1,u*1.05))*(1+.25*pulse),i%13?'#a5e4ffb0':'#e9fbff')}
  if(shock>0&&shock<1)keep(()=>{
   c.globalAlpha*=Math.sin(Math.PI*shock)
   for(let i=0;i<4;i++){
    const at=(u,side)=>{const r=shock*(250-150*u)+side*9*(1-shock*.5)*Math.sin(Math.PI*u),q=i*TAU/4+shock*2.4-u*1.9;return [r*Math.cos(q),r*Math.sin(q)]}
    c.beginPath();for(let j=0;j<=36;j++)c.lineTo(...at(j/36,1));for(let j=36;j>=0;j--)c.lineTo(...at(j/36,-1));c.closePath();c.fillStyle='#7fdcff70';c.fill()
   }
  })

  const R=26+4*pulse+6*Math.sin(Math.PI*shock)
  const g=c.createRadialGradient(0,0,0,0,0,R*2)
  ;['#010617','#041335','#138adc','#1761cb55','#004cff00'].forEach((k,i)=>g.addColorStop(i/4,k))
  dot(0,0,R*2,g)
  for(let i=0;i<3;i++){
   const a=clock*1.65+i*TAU/3
   c.beginPath();c.arc(0,0,R+i-1,a,a+1.48)
   yk_line('#52eaff50',4);yk_line('#a6fbff',1)
  }
 })
 })
}
function gd_wake(path,t,end,size){
 const N=30,pts=Array.from({length:N+1},(_,j)=>path(ease(t-.4*j/N,end-1.1,end)))
 let len=0;for(let j=1;j<=N;j++)len+=Math.hypot(pts[j][0]-pts[j-1][0],pts[j][1]-pts[j-1][1])
 const live=clamp(len/34);if(live<.03)return
 const L=[],R=[]
 for(let j=0;j<=N;j++){const u=j/N,p=pts[Math.max(0,j-1)],q=pts[Math.min(N,j+1)],m=Math.hypot(p[0]-q[0],p[1]-q[1])||1,w=size*.43*live*(1-u)**1.25*(1+.07*Math.sin(u*13-t*16)),dx=(p[1]-q[1])/m*w,dy=(q[0]-p[0])/m*w
  L.push([pts[j][0]+dx,pts[j][1]+dy,dx,dy]);R.push([pts[j][0]-dx,pts[j][1]-dy])}
 const tail=pts[N],fade=(h,m)=>yk_gradient(...pts[0],...tail,h,m,'#4fc3ff00')
 if(Math.hypot(pts[0][0]-tail[0],pts[0][1]-tail[1])<2)return
 keep(()=>{c.lineJoin=c.lineCap='round'
  c.beginPath();for(const q of L)c.lineTo(q[0],q[1]);for(const q of R.slice().reverse())c.lineTo(...q);c.closePath()
  c.fillStyle=fade('#8fe0ffd0','#3f9fff78');c.fill()
  // Kenarda ışık, içte parlak damar
  c.beginPath();for(const q of L)c.lineTo(q[0],q[1]);yk_line(fade('#f0fcff','#a9e6ff90'),1)
  c.beginPath();for(let j=0;j<=N*.7;j++)c.lineTo(pts[j][0]-L[j][2]*.35,pts[j][1]-L[j][3]*.35);yk_line(fade('#ffffffc0','#c5efff60'),1.5*live)
  for(let j=0;j<5;j++){const n=8+j*5,q=L[Math.min(N,n)],z=(j%2?-1:1)*(1.3+n*.05);dot(pts[n][0]+q[2]*z,pts[n][1]+q[3]*z,(1.9-j*.27)*live,'#c9f1ffd0')}
 })
}
function aktar(x,y,t,p){
 c.fillStyle='#061226';c.fillRect(x-300,y-330,600,660)
 const f=t-8,m=ease(f,.35,.95),u=ease(f,0,.85)
 keep(()=>{
  c.translate(x,y)
  let pulse=0
  for(let i=0;i<12;i++)pulse+=Math.sin(Math.PI*clamp((t-1.55-i*.54)/.39))**2
  girdap(0,0,790*(1-.85*u),t,{pulse,alpha:1-u})
  for(let i=0;i<12;i++){
   const end=1.55+i*.54
   if(t<end-1.1||t>end+.4)continue
   const path=q=>{
    const b=i*2.4+q*3.7,r=350*(1-q)
    return [r*Math.cos(b),r*Math.sin(b)]
   }
   const q=ease(t,end-1.1,end)
   gd_wake(path,t,end,38)
   tile(i%3,...path(q),38*(1-ease(q,.65,1)),1,q*4)
  }
  if(f<.45)keep(()=>{
   c.globalAlpha*=1-ease(f,.1,.45)
   c.scale(1.5,1);glow(0,0,120,'#020817',1);glow(0,0,110,'#020817',.83);c.scale(2/3,1)
   head('%'+Math.round(p*100),0,-24,52,'#fff','center')
   text('Ece’nin telefonuna gidiyor',0,19,16,'#fff',700,'center')
   text(Math.round(p*124)+' / 124 MB · 24 MB/sn',0,44,14,'#daeeff',600,'center')
  })
  if(f<=0)return
  const l=Math.max(0,f-.95),z=1+.09*Math.exp(-5*l)*Math.sin(12*l)
  glow(0,0,175,BLUE,(.35+.65*Math.exp(-Math.abs(f-.95)*6))*ease(f,0,.3))
  for(let i=0;i<44;i++){
   const g=ease(f,.05+i%11*.035,.85+i%7*.03),b=i*2.399+g*3.2,r=mix(110+50*(i*.37%1),18,g)
   dot(r*Math.cos(b),r*Math.sin(b),2*Math.sin(Math.PI*g),'#a6deff')
  }
  // Göz damlaya dönüşür.
  c.scale(z,z);c.beginPath()
  const r=mix(62,48,m)
  c.moveTo(0,-62)
  for(const j of [1,-1]){
   c.save();c.scale(j,1)
   const a=[mix(34,10,m),mix(-62,-45,m),r,mix(-34,-17,m)],b=[r,mix(34,41,m),mix(34,27,m),62],h=14*m
   if(j>0){c.bezierCurveTo(...a,r,h);c.bezierCurveTo(...b,0,62)}
   else{c.bezierCurveTo(b[2],b[3],b[0],b[1],r,h);c.bezierCurveTo(a[2],a[3],a[0],a[1],0,-62)}
   c.restore()
  }
  c.closePath();c.lineJoin='round'
  c.globalAlpha*=ease(f,.12,.5);c.fillStyle=yk_gradient(0,-62,0,62,'#80dfff',BLUE,'#155dcc')
  keep(()=>{c.globalAlpha*=1-ease(f,.75,1.35);c.fill()})
  yk_line('#e2f6ff',3+6*m)
  const v=f-.6
  if(v>0)inDrop(0,0,123,()=>{c.globalAlpha*=ease(v,0,.4);c.translate(20,24);c.rotate(-5.5*Math.exp(-4.5*v)*Math.cos(6.75*v));c.translate(-20,-24);c.lineWidth=2.7;c.stroke(ARROWS)})
  c.restore();c.save();c.translate(x,y);c.globalAlpha*=ease(f,1.1,1.6);head('Gönderildi',0,112,24,'#fff','center');text('3 dosya · 124 MB',0,142,14,'#c3d2e8',500,'center')
 })
}
/* Zerreler Androp simgesine toplanır */
function finale(x,y,s,f){if(f<=0)return;const g=ease(f,0,.6),land=f-.6;glow(x,y,s*2,BLUE,.4*g+Math.exp(-Math.abs(land)*7)*.7);keep(()=>{c.globalCompositeOperation='lighter';for(let i=0;i<34;i++){const u=ease(f,(i%9)*.03,.5+(i%7)*.03);if(u<1){const a=i*2.4+u*3.4,r=mix(s*(1.7+(i*.37%1)),s*.2,u);c.globalAlpha=Math.sin(Math.PI*clamp(u+.1));dot(x+Math.cos(a)*r,y+Math.sin(a)*r,i%4?2:3,i%3?'#8fcbff':'#fff')}}})
 const z=spring((f-.45)*1.4);if(f>.45){keep(()=>{c.translate(x,y);c.scale(z,z);badge(0,0,s,(1-z)*-4)})}for(let i=0;i<2;i++){const u=lin(land,i*.12,.9+i*.12);if(u>0&&u<1)keep(()=>{c.globalAlpha=(1-u)**2;c.strokeStyle='#bfe4ff';c.lineWidth=3*(1-u)+.4;c.beginPath();c.arc(x,y,s*(.6+u*1.7),0,TAU);c.stroke()})}}
const bez=(p,f)=>{const g=1-f,k=[g*g*g,3*g*g*f,3*g*f*f,f*f*f];return [0,1].map(i=>k[0]*p[0][i]+k[1]*p[1][i]+k[2]*p[2][i]+k[3]*p[3][i])}
/* Dosya yöneticisi: masaüstünün kendi penceresi */
const FILES=[[0,'Sahil.jpg'],[1,'Tatil.mp4'],[2,'Sunum.pdf'],[0,'Dağ.jpg'],[3,'Kayıt.m4a'],[2,'Bütçe.xlsx'],[0,'Yayla.jpg'],[1,'Klip.mp4'],[2,'Notlar.txt'],[0,'Köy.jpg'],[3,'Ezgi.mp3'],[2,'Ödev.docx'],[0,'Kar.jpg'],[1,'Dron.mp4'],[2,'Liste.pdf']]
const FM={win:'Belgeler',mac:'Belgeler',linux:'Belgeler'}
const cell=(x,y,i,n=2)=>[x+68+(i%n)*104,y+112+Math.floor(i/n)*112]
function files(os,x,y,w,h,sel=[],gone=0){frame(os,x,y,w,h,FM[os],()=>{const N=x<100?2:Math.floor((w-20)/104);FILES.slice(0,x<100?6:N*3).forEach(([k,n],i)=>{const [a,b]=cell(x,y,i,N),s=sel.includes(i);if(s){box(a-46,b-40,92,94,8,K.on);line(a-46,b-40,92,94,8,'#4da3ffaa')}tile(k,a,b-6,46,s?1-gone*.6:1);text(n,a,b+37,12.5,INK,500,'center')})},0,false)}
const stack=(x,y,s,rot=0,a=1,n=3)=>{for(let i=n-1;i>=0;i--)tile([0,1,2][i],x+i*7,y-i*6,s,a,rot+i*.12);if(n>1&&a>.3){dot(x-s*.55,y-s*.55,11,BLUE);text(String(n),x-s*.55,y-s*.55+.5,12.5,'#04101f',700,'center')}}

/* Açılış filmi: damlalar toplanır, müziğin vuruşunda Androp olur */
let zerre
const ornek=(f,w,h,n)=>{const e=document.createElement('canvas');e.width=w;e.height=h;const g=e.getContext('2d'),q=[];f(g);const v=g.getImageData(0,0,w,h).data;for(let y=0;y<h;y+=2)for(let x=0;x<w;x+=2)if(v[(y*w+x)*4+3]>110)q.push([x-w/2,y-h/2]);return Array.from({length:n},(_,i)=>q[Math.floor((i*.6180339%1)*q.length)]||[0,0])}
const zerreler=()=>zerre||(zerre={logo:ornek(g=>{g.scale(4,4);g.lineWidth=2.7;g.lineCap=g.lineJoin='round';g.stroke(DROP);g.stroke(ARROWS)},160,160,230),ad:ornek(g=>{g.font='800 62px Manrope,system-ui,sans-serif';g.textAlign='center';g.textBaseline='middle';g.fillText('Androp',150,42)},300,84,330)})
const HIT=9.6
function film(x,y,t){
 const Z=zerreler(),beat=Math.exp(-((t%1.2)/1.2)*4)*ease(t,.2,2)*(1-ease(t,9.2,9.6)),sq=ease(t,8.4,HIT),fin=ease(t,HIT-1,HIT+.15)
 c.fillStyle='#020711';c.fillRect(x-520,y-340,1040,680);glow(x,y-20,330,'#1f6fd6',.34+.16*beat);glow(x,y-34,260,'#8fd0ff',.8*Math.exp(-Math.abs(t-HIT)*4))
 keep(()=>{for(let i=0;i<560;i++){const u=i*.618%1,q=i*.377%1,part=i<230,to=part?Z.logo[i]:Z.ad[i-230],a=i*2.399+t*(.32+.1*q)+2.4*sq*sq,r=(196+92*q+18*Math.sin(4*a+t*1.8+5*q))*(1+.05*beat)*(1-.25*sq)
  const px=Math.cos(a)*r*1.24,py=Math.sin(a)*r*.62-20+12*Math.sin(a*3+q*5+t),g=ease(t,HIT-1.1+u*.45,HIT-.2+u*.35),k=Math.sin(Math.PI*g)*46,show=ease(t,u*1.6,.7+u*1.6)*(1-ease(t,HIT+.25,HIT+.7))
  if(show<=0)continue;c.globalAlpha=show*(.35+.6*q);dot(x+mix(px,to[0],g)+k*Math.sin(a),y+mix(py,to[1]+(part?-52:72),g)-k*Math.cos(a),(1.1+q*1.5)*(1-.25*g)*(1+.35*beat),i%9?'#4da3ff':'#bfe4ff')}})
 // Telefon, tablet ve bilgisayar; dosyalar aralarında akar
 const gir=out(t,.5,1.7)*(1-ease(t,8.3,9));if(gir>0)keep(()=>{c.globalAlpha=gir;const D=[['phone',-168,62,118],['lap',168,136,92],['tab',0,96,124]];D.forEach(([k,dx,w,h],i)=>{const v=i<2?1:out(t,4.7,5.6);if(v<=0)return;keep(()=>{c.globalAlpha*=v;const X=x+dx*(1-.12*sq),Y=y-26+(i>1?(-64+(1-v)*26):0)+4*Math.sin(t*1.3+i);glow(X,Y,90,BLUE,.3+.25*beat);box(X-w/2,Y-h/2,w,h,i===1?8:13,'#0a1d3c');line(X-w/2,Y-h/2,w,h,i===1?8:13,'#a9d4ff',1.5);if(i===1)box(X-w/2-14,Y+h/2+1,w+28,7,3.5,'#a9d4ff');logo(X,Y,30,'#8fd0ff',t*1.4)})})
  for(let i=0;i<9;i++){const f=(t-1.6-i*.72)/1.5;if(f<=0||f>=1)continue;const e=ease(f),back=i%3===2,q=back?1-e:e,Y=y-26-(t>5&&i%2?-1:1)*92*Math.sin(Math.PI*q);tile(i%4,x+mix(-150,150,q),Y,30*Math.sin(Math.PI*Math.min(1,f*1.02))**.4,1,.25*Math.sin(t*3+i))}})
 const soz=(s,a,b)=>{const v=out(t,a,a+.6)*(1-ease(t,b-.4,b));if(v>0)keep(()=>{c.globalAlpha=v;head(s,x,y+192+(1-v)*12,30,'#f2f7ff','center')})}
 soz('Yaklaştır. Gönder.',.7,4.6);soz('Telefon, tablet, bilgisayar.',4.8,8.9)
 const l=t-HIT;if(l>-.02)keep(()=>{const v=ease(l,.1,.5);c.globalAlpha=v;logo(x,y-52,144,'#4da3ff',-(1-spring(l*1.1))*3.4);head('Androp',x,y+72,62,'#f2f7ff','center')});for(let i=0;i<3;i++){const u=lin(l,i*.13,1.3+i*.13);if(u>0&&u<1)keep(()=>{c.globalAlpha=(1-u)**2;c.strokeStyle='#bfe4ff';c.lineWidth=4*(1-u)+.5;c.beginPath();c.arc(x,y-40,60+u*430,0,TAU);c.stroke()})}
}
function gelenKutusu(x,y){head('Gelen kutusu',x+8,y+24,27);box(x+512,y+4,310,42,21,K.glass);line(x+512,y+4,310,42,21,K.edge);box(x+516,y+8,151,34,17,K.on);text('Alınanlar',x+591,y+25.5,13.5,BLUE,600,'center');text('Gönderilenler',x+744,y+25.5,13.5,MUTE,500,'center')
 ;[['apps','Uygulamalar','3'],['photo','Fotoğraflar','128'],['play','Videolar','14'],['doc','Belgeler','9']].forEach(([i,n,k],q)=>{const X=x+q*208;box(X,y+66,196,104,22,K.glass);line(X,y+66,196,104,22,K.edge);icon(i,X+30,y+96,25,BLUE);head(k,X+176,y+96,19,INK,'right');text(n,X+18,y+146,14.5,INK,600)})
 head('Bugün',x+8,y+202,18);kume(x,y+224,820,5);[[0,'Düğün fotoğrafları','Ece’nin telefonu · 42 dosya','14:20'],[1,'Yayla.mp4','Salon tableti · 1,2 GB','13:05'],[2,'Ders notları.pdf','Mert’in dizüstü · 8 MB','11:48'],[3,'Kayıt.m4a','Ece’nin telefonu · 24 MB','10:31'],[0,'Sahil.jpg','Ece’nin telefonu · 5 MB','09:12']].forEach(([i,a,b,d],k)=>{satir(x,y+224+k*62,820,i,a,b,null);text(d,x+798,y+255+k*62,13,MUTE,500,'right')})}
function cihazlar(x,y,t){head('Cihazlar',x+8,y+24,27);box(x,y+58,400,96,24,K.glass);line(x,y+58,400,96,24,K.edge);dot(x+52,y+106,30,K.on);icon('lap',x+52,y+106,30,BLUE);text('Bu cihaz',x+98,y+82,13,MUTE);text('Sadullah’ın bilgisayarı',x+98,y+105,18,INK,600);text('Görünür · Herkese, 10 dk',x+98,y+129,13,BLUE,600)
 etiket('GÜVENİLEN CİHAZLAR',x+8,y+182);kume(x,y+200,400,3,74);DEV.forEach((d,i)=>{const Y=y+200+i*74;profile(d,x+38,Y+37,21,t*1.57+i);text(d.n,x+74,Y+27,15,INK,600);text(i<2?'Şimdi yakında · Her zaman kabul et':'Dün görüldü',x+74,Y+49,12.5,i<2?BLUE:MUTE);salter(x+382,Y+37,i<2)})
 etiket('BAĞLAN',x+428,y+44);[['qr','QR ile bağlan','Kodu telefonundan tara'],['globe','Androp Web','Kurulum yapmadan gönder'],['phones','Yeni telefona taşı','Verilerini aktar']].forEach(([i,a,b],k)=>{const Y=y+62+k*96;box(x+420,Y,400,84,22,K.glass);line(x+420,Y,400,84,22,K.edge);icon(i,x+458,Y+42,27,BLUE);text(a,x+494,Y+32,15.5,INK,600);text(b,x+494,Y+54,13,MUTE)})}
function ayarlar(x,y){head('Ayarlar',x+8,y+24,27);const grup=(X,Y,n,L)=>{etiket(n,X+8,Y);kume(X,Y+18,400,L.length,66);L.forEach(([a,b,v],i)=>{const q=Y+18+i*66;text(a,X+20,q+25,15,INK,600);text(b,X+20,q+46,12.5,MUTE);if(typeof v==='string')text(v,X+380,q+34,13.5,BLUE,600,'right');else salter(X+382,q+33,v)})}
 grup(x,y+70,'PAYLAŞIM',[['Görünürlük','Seni kimler görsün','Herkes, 10 dk'],['Yaklaşınca bağlan','Telefonu bilgisayara yaklaştır',true],['Kayıt yeri','Gelen dosyalar buraya iner','İndirilenler']]);grup(x,y+318,'BİLGİSAYAR',[['Açılışta başlat','Simge hep hazır dursun',true],['Sağ tık menüsü','“Androp ile gönder”',true]]);grup(x+420,y+70,'GÖRÜNÜM VE SES',[['Tema','Telefonundaki gibi','Sistemle aynı'],['Açılış sesi','Androp açılırken kısa damla sesi',true],['Bitiş sesi','Aktarım tamamlanınca',true]])}
/* ---------- sahneler: süre, poz anı, altyazı, kamera [cx,cy,geniş,dar], çizim ---------- */
const SC={
 film:{d:14.5,pose:11.2,say:[[0,'Damlalar uyanıyor'],[2.4,'Dosyalar cihazlar arasında akıyor'],[4.8,'Telefon, tablet, bilgisayar'],[8.4,'Damlalar toplanıyor'],[9.6,'Androp'],[12.3,'Ana pencere hazır']],
  cam:(t,os,slim)=>[slim?mix(640,532,ease(t,12.2,13.4)):640,394,mix(1130,1240,ease(t,12,13.4)),mix(600,540,ease(t,12,13.4))],
  draw(os,t){wall(os,t);bars(os,t);const w={x:150,y:84},v=ease(t,12.1,13.2),x=640,y=394;if(v<1)frame(os,w.x,w.y,WW,WH,'',()=>film(x,y,t),0,false);if(v>0)keep(()=>{const [cx,cy]=pool(w);c.beginPath();c.arc(cx,cy,v*900,0,TAU);c.clip();main(os,w,t,{});c.restore();c.save();if(v<1){c.globalAlpha=(1-v)*.8;c.strokeStyle='#85d5ff';c.lineWidth=3;c.beginPath();c.arc(cx,cy,v*900,0,TAU);c.stroke()}})}},
 sekme:{d:12,pose:3,say:[[0,'Menü, telefondakiyle aynı'],[1.2,'Gelen: aldıkların ve gönderdiklerin'],[4.6,'Cihazlar: güvendiklerin'],[8,'Ayarlar: tema ve sesler']],
  cam:(t,os,slim)=>{const q=[1.2,4.6,8].map(a=>ease(t,a+.9,a+2.3)*(1-ease(t,a+2.9,a+3.35))),v=q[0]+q[1]+q[2];return [slim?mix(388,880,v):600,394,mix(1240,1180,ease(t,.5,2)),500]},
  draw(os,t){wall(os,t);bars(os,t);const w={x:150,y:84},tab=ease(t,1.1,1.5)+ease(t,4.5,4.9)+ease(t,7.9,8.3),n=Math.round(tab),P=[null,gelenKutusu,cihazlar,ayarlar][n],a=[1.2,1.2,4.6,8][n],v=out(t,a,a+.5);main(os,w,t,{tab,page:P&&((x,y)=>keep(()=>{c.globalAlpha=v;c.translate(0,(1-v)*16);P(x,y,t)}))})
   const my=w.y+(os==='mac'?52:62)+44,k=mix(mix(mix(my+60,my+76,ease(t,.3,1)),my+152,ease(t,3.9,4.4)),my+228,ease(t,7.3,7.8));mouse(os,w.x+66,k,[1.1,4.5,7.9].reduce((s,q)=>s+Math.sin(Math.PI*lin(t,q-.1,q+.25)),0))}},
 ana:{d:8.5,pose:5,say:[[0,'Damlalar dönüyor'],[1,'Damlalar birleşiyor, cihazlar beliriyor'],[4.2,'İmleç yaklaşınca cihaz öne çıkıyor'],[6.6,'Damlalar dönmeye devam ediyor']],
  cam:(t,os,slim)=>[640+mix(0,slim?-108:-20,ease(t,.8,2)),400,mix(1280,1180,ease(t,.6,2)),mix(640,520,ease(t,.8,2))],
  draw(os,t){const w={x:150,y:mix(130,84,out(t,0,.7))};wall(os,t);bars(os,t);const show=DEV.map((_,i)=>clamp((t-.65-i*.91)/1.42))
   const [cx,cy]=pool(w),m=ease(t,3.7,4.6),mx=mix(cx+260,cx+DEV[0].x+8,m),my=mix(cy+210,cy+DEV[0].y+8,m),lv=ease(t,6.4,7.2),X=mix(mx,cx+215,lv),Y=mix(my,cy+190,lv),hot=ease(t,4.3,4.6)*(1-ease(t,6.4,6.8))
   keep(()=>{c.globalAlpha=out(t,0,.5);main(os,w,t,{show,hots:[hot],foot:t<4?'Yakındaki cihazlar aranıyor':undefined})});if(t>3.4)mouse(os,X,Y)}},
 birak:{d:9,pose:5.05,say:[[0,'Dosyaları seç'],[1.3,'Tut ve sürükle'],[2.9,'Damlalar dosyaların çevresinde kıvrılıyor'],[4.4,'Girdap dosyaları içine çekiyor'],[6,'Bağlandı, gönderim başlıyor']],
  cam:(t,os,slim)=>{const g=ease(t,1.5,4.05),v=ease(t,5.4,7.6);return [mix(slim?mix(242,795,g):mix(520,700,g),658,v),mix(347,414,v),1120,mix(470,570,v)]},
  draw(os,t){wall(os,t);bars(os,t);const w={x:276,y:84},[cx,cy]=pool(w),[dx,dy]=drift(DEV[0],Math.min(t,4.4)),tx=cx+dx,ty=cy+dy,[ax,ay]=cell(24,130,0);const g=ease(t,1.5,4.05),p=[[ax,ay],[ax+140,ay+190],[cx-90,cy+90],[tx,ty]],[mx0,my0]=bez(p,g)
   const come=ease(t,.2,1),mx=t<1.5?mix(ax+90,ax+6,come):mx0+6,my=t<1.5?mix(ay+150,ay+4,come):my0+4,hot=ease(t,3.6,4)*(1-ease(t,7.6,8.4)),v=ease(t,5.35,7.95),a=ease(t,4.4,4.85)
   main(os,w,t,{pull:[mx0,my0,ease(t,2.4,3)],focus:.14+.86*hot,hots:[hot],hide:a,foot:t>3.6?'Ece’nin telefonu · 3 dosya · 124 MB':undefined,over:(x,y)=>{
    if(!a)return
    const X=mix(tx,x,v),Y=mix(ty,y,v),span=mix(245,790,v)
    keep(()=>{c.globalAlpha*=v;c.fillStyle='#061226';c.fillRect(x-300,y-330,600,660)})
    glow(X,Y,span*.55,'#061226',a)
    girdap(X,Y,span,t,{alpha:a,hit:a*(1-ease(t,4.9,5.7)),shock:ease(t,4.4,5.6)})
   }})
   keep(()=>{c.beginPath();c.rect(0,0,276,H);c.clip();files(os,24,130,470,460,t>.9?[0,1,2]:t>.6?[0]:[],ease(t,1.5,1.9))})
   if(t>1.35&&t<5.4){const k=lin(t,4.45,5.3),e=k*k*(3-2*k);for(let i=2;i>=0;i--){const a=i*2.1+e*9,r=mix(0,78,Math.sin(Math.PI*Math.min(1,e*1.15)))*(1-e*.55);tile([0,1,2][i],mx0+(10+i*7)*(1-e)+Math.cos(a)*r*(k>0),my0+(22-i*6)*(1-e)+Math.sin(a)*r*(k>0),mix(38,7,e)*spring((t-1.35)*2),1-ease(k,.85,1),i*.12+e*7)}if(!k)keep(()=>{dot(mx0-10,my0+2,11,BLUE);text('3',mx0-10,my0+2.5,12.5,'#04101f',700,'center')})}
   if(t<5.3)mouse(os,mix(mx,mx+70,ease(t,5.2,6.4)),mix(my,my+110,ease(t,5.2,6.4)),t<4.4?ease(t,1.2,1.4):1-ease(t,4.4,4.6))}},
 akis:{d:12,pose:4.6,say:[[0,'Girdap dönüyor'],[1,'Dosyalar girdabın merkezine dalıyor'],[8,'Aktarım tamamlandı'],[9.3,'Girdap Androp damlasına dönüşüyor']],
  cam:(t,os,slim)=>[slim?532:600,os==='mac'?394:417,1180,mix(540,370,ease(t,8,9.6))],
  draw(os,t){wall(os,t);bars(os,t);const p=lin(t,1.1,8),done=p===1
   main(os,{x:150,y:84},t,{flow:(x,y)=>aktar(x,y,t,p),rows:[[0,'Sahil.jpg ve 2 dosya',done?'Ece’nin telefonu · 124 MB':Math.round(124*p)+' / 124 MB · 24 MB/sn',done?null:p,done],...SON.slice(0,2)]})}},
 gelen:{d:10,pose:2.6,say:[[0,'Androp kapalı, masanda başka iş var'],[1,'İstek, sistemin kendi yerinde beliriyor'],[3.4,'Kabul et'],[4.1,'Damla simgeye düşüyor, orada doluyor'],[7.4,'İndirilenler’de hazır']],
  cam:(t,os)=>{const [ax,ay]=spot(os),n=NOTE(os),v=ease(t,4.1,5.1),z=ease(t,.5,1.4);return [mix(640,mix(n.x+176,ax,v),z),mix(400,mix(n.y+80,ay-70,v),z),mix(1280,mix(860,760,v),z),mix(640,mix(410,400,v),z)]},
  draw(os,t){wall(os,t);files(os,250,150,560,430);const p=lin(t,5,7.4),[ax,ay]=spot(os),n=NOTE(os),i=os==='win'?out(t,.9,1.35):spring((t-.9)*1.5),go=ease(t,3.95,4.35),ok=[n.x+264,n.y+111]
   bars(os,t,{ring:t>4.85&&t<8.2?p:null,turn:t<3.5?ease(t,.8,2)*TAU:0})
   const X=os==='win'?mix(W+10,n.x,i):n.x,Y=os==='win'?n.y:mix(n.y-190,n.y,i);if(i>0&&go<1)keep(()=>{c.globalAlpha=1-go;c.translate(ok[0]*go,ok[1]*go);c.scale(1-go*.85,1-go*.85);note(os,X,Y,t,'Ece’nin telefonu','8 dosya · 124 MB göndermek istiyor',ease(t,3.1,3.3))})
   if(t>4.05&&t<5.3){const f=lin(t,4.1,4.95),u=f*f,x=mix(ok[0],ax,f),y=mix(ok[1],ay,u)-70*Math.sin(Math.PI*f)*(os==='win'?1:.2);if(f<1){glow(x,y,46,BLUE,.8);inDrop(x,y,mix(34,26,f),()=>{c.fillStyle='#9ad6ff';c.fill(DROP);c.strokeStyle='#fff';c.lineWidth=1.4;c.stroke(DROP)})}else for(let k=0;k<10;k++){const v=lin(t,4.95,5.3),a=-Math.PI*(k+.5)/10;keep(()=>{c.globalAlpha=1-v;dot(ax+Math.cos(a)*46*v,ay-20+Math.sin(a)*40*v+30*v*v,3*(1-v)+.5,'#bfe4ff')})}}
   const e=spring((t-7.5)*1.5),bx=clamp((ax-155)/(W-310))*(W-310)-0,by=ay-(os==='win'?112:140);if(e>0){const q=1-ease(t,9.4,9.9);keep(()=>{c.globalAlpha=q*clamp(e);c.translate(bx+155,by+76);c.scale(e,e);c.translate(-155,-76);shade(0,0,310,66,14);box(0,0,310,66,14,K.menu);line(0,0,310,66,14,K.edge);stack(34,38,24,0,1,1);head('8 dosya hazır',60,24,15);text('İndirilenler',60,44,13,MUTE);box(198,16,98,34,9,BLUE);text('Göster',247,33.5,13.5,'#04101f',700,'center')})}
   const m=ease(t,2.1,3.1);if(t<7)mouse(os,mix(560,ok[0]+6,m)+60*ease(t,4,5),mix(470,ok[1]+4,m)+60*ease(t,4,5),Math.sin(Math.PI*lin(t,3.3,3.75)))}},
 tepsi:{d:9,pose:3.2,say:[[0,'Androp simgesi hep elinin altında'],[1,'Tıkla: panel simgeden damlıyor'],[3.4,'Dosyayı doğrudan panele bırak'],[5.6,'Ana pencere açılmadan gidiyor']],
  cam:(t,os,slim)=>{const q=PANEL(os),z=ease(t,.3,1.4),b=slim?ease(t,2.2,3.1)*(1-ease(t,3.35,4.3)):0,h=slim?160:40;return [mix(640,mix(q.x+h,260,b),z),mix(400,mix(q.y+195,300,b),z),mix(1280,980,z),mix(640,430,z)]},
  draw(os,t){const [tx,ty]=TRAY[os],q=PANEL(os),o=spring((t-1.15)*1.35),k=clamp(o),up=os==='win',g=ease(t,3.4,5.1),[fx,fy]=[cell(120,180,1,4)[0],cell(120,180,1,4)[1]-4],cx=q.x+160,row1=q.y+118,drop=lin(t,5.2,6),p=lin(t,6,8.3);wall(os,t);files(os,120,180,520,400,t>3.2?[1]:[],g)
   bars(os,t,{hot:t>.7?1:0});const ay=up?q.y+390:q.y
   if(o>0)keep(()=>{/* sıvı boyun: panel simgeden kopan bir damla gibi açılır */const neck=(1-ease(t,1.3,1.6)),w0=mix(6,160,k);if(neck>0){c.globalAlpha=neck;c.fillStyle=K.card;c.beginPath();const d=up?-1:1;c.moveTo(tx-9,ty+12*d);c.quadraticCurveTo(tx-5,mix(ty,ay,.55),tx-w0*.32,ay);c.lineTo(tx+w0*.32,ay);c.quadraticCurveTo(tx+5,mix(ty,ay,.55),tx+9,ty+12*d);c.fill()}
    c.globalAlpha=clamp(o*1.6);c.translate(tx,ay);c.scale(mix(.12,1,o),mix(.05,1,o));c.translate(-tx,-ay);const r=os==='win'?9:16;shade(q.x,q.y,320,390,r);box(q.x,q.y,320,390,r,K.card);line(q.x,q.y,320,390,r,K.edge);c.globalAlpha*=ease(t,1.2,1.38)
    logo(q.x+30,q.y+31,23,BLUE);head('Androp',q.x+48,q.y+32,17);text('Görünür',q.x+276,q.y+32,13,PALE,600,'right');dot(q.x+290,q.y+32,4.5,BLUE);text('Yakındakiler',q.x+20,q.y+72,12.5,MUTE,600)
    DEV.forEach((d,i)=>{const y=q.y+118+i*60,h=i?0:ease(t,4.6,5)*(1-ease(t,8.5,8.9));keep(()=>{const s=spring((t-1.28-i*.08)*1.8);c.globalAlpha*=clamp(s);c.translate(0,(1-s)*14);box(q.x+12,y-26,296,52,11,h?`rgba(77,163,255,${.1+.2*h})`:K.glass);if(h>.1)line(q.x+12,y-26,296,52,11,'#9bd4ff');if(!i&&p>0&&p<1)tank(q.x+42,y,30,p,t);else if(!i&&p>=1)finale(q.x+42,y,32,(t-8.25)*1.5+.35);else profile(d,q.x+42,y,17,t*1.57+i);text(d.n,q.x+70,y-(!i&&t>5.9?8:0),14,INK,600);if(!i&&t>5.9)text(p<1?`Tatil.mp4 · %${Math.round(p*100)}`:'Gönderildi',q.x+70,y+11,12.5,p<1?MUTE:PALE)})})
    keep(()=>{const y=q.y+278;c.setLineDash([6,6]);line(q.x+12,y,296,64,12,BLUE,1.4);text('Dosyayı buraya ya da kişiye bırak',cx,y+32,13.5,K.sec,500,'center')});text('Pencereyi aç',q.x+20,q.y+367,13.5,PALE,600);icon('gear',q.x+292,q.y+367,17,MUTE)})
   if(drop>0&&drop<1)girdap(q.x+42,row1,60,t,{alpha:Math.sin(Math.PI*drop),shock:drop});const dx=mix(fx,q.x+60,g),dy=mix(fy,row1,g)-60*Math.sin(Math.PI*g);if(t>3.3&&t<6)tile(1,mix(dx+14,q.x+42,drop),mix(dy+18,row1,drop),mix(40,6,drop),1-ease(drop,.8,1),drop*8)
   const a=ease(t,.1,.75),b=ease(t,2.2,3.2),mx=t<2.2?mix(tx-160,tx+3,a):t<3.35?mix(tx+3,fx,b):dx,my=t<2.2?mix(up?ty-170:ty+190,ty+3,a):t<3.35?mix(ty+3,fy,b):dy;mouse(os,mix(mx,mx-40,ease(t,5.6,6.6)),mix(my,my+90,ease(t,5.6,6.6)),t<2?Math.sin(Math.PI*lin(t,.85,1.2)):ease(t,3.25,3.4)*(1-ease(t,5.15,5.3)))}},
 sag:{d:9.5,pose:4.3,say:[[0,'Dosyaya sağ tıkla'],[1.3,'“Androp ile gönder” menünün içinde'],[2.9,'Kişi seçici imlecin yanında açılıyor'],[4.8,'Deste çözülüp kişiye akıyor'],[7,'Gönderildi, pencere hiç açılmadı']],
  cam:t=>[mix(640,mix(590,640,ease(t,2.8,3.6)),ease(t,.3,1.4)),mix(400,mix(390,400,ease(t,2.8,3.6)),ease(t,.3,1.4)),mix(1280,900,ease(t,.3,1.6)),mix(640,mix(430,450,ease(t,2.8,3.6)),ease(t,.3,1.4))],
  draw(os,t){wall(os,t);files(os,300,130,620,480,[0,1,2]);bars(os,t);const [fx,fy]=cell(300,130,1,5),mx=fx+14,my=fy+10,r=os==='win'?8:12,m=out(t,1.1,1.35)*(1-ease(t,2.75,2.95)),hv=ease(t,1.9,2.2),items=os==='mac'?['Aç','Hızlı Bak','Paylaş…']:os==='win'?['Aç','Kopyala','Yeniden adlandır']:['Aç','Kes','Yeniden Adlandır…']
   if(m>0)keep(()=>{c.globalAlpha=m;c.translate(0,(1-m)*-8);shade(mx,my,232,178,r);box(mx,my,232,178,r,K.menu);line(mx,my,232,178,r,K.edge);items.forEach((s,i)=>text(s,mx+(os==='win'?44:18),my+27+i*34,14,INK));c.fillStyle=K.edge;c.fillRect(mx+10,my+122,212,1);box(mx+6,my+130,220,40,os==='win'?5:8,`rgba(77,163,255,${.1+.9*hv})`);const k=hv>.5?'#04101f':PALE;logo(mx+26,my+150,20,k,hv*TAU*.5,1,3);text('Androp ile gönder',mx+46,my+150.5,14,hv>.5?'#04101f':INK,700)})
   const o=spring((t-2.9)*1.5),X=640,Y=230,go=ease(t,7.9,8.4);if(o>0&&go<1)keep(()=>{c.globalAlpha=clamp(o)*(1-go);c.translate(X,Y+140);c.scale(mix(.8,1,o)*(1-go*.1),mix(.8,1,o)*(1-go*.1));c.translate(-X,-Y-140);shade(X-172,Y,344,318,16);box(X-172,Y,344,318,16,K.menu);line(X-172,Y,344,318,16,K.edge);head('3 dosyayı gönder',X-92,Y+42,18);text('124 MB',X-92,Y+65,13,MUTE)
    DEV.forEach((d,i)=>{const y=Y+126+i*62,s=spring((t-3.15-i*.09)*1.6),h=i?0:ease(t,4.3,4.6);keep(()=>{c.globalAlpha*=clamp(s);c.translate((1-s)*18,0);box(X-158,y-27,316,54,12,`rgba(77,163,255,${.07+.22*h})`);if(h>.1)line(X-158,y-27,316,54,12,'#9bd4ff');const p=lin(t,5.7,7);if(!i&&p>0&&p<1)tank(X-128,y,32,p,t);else if(!i&&p>=1)finale(X-128,y,34,(t-7)*1.5+.35);else profile(d,X-128,y,18,t*1.57+i);text(d.n,X-98,y,14.5,INK,600);text(!i&&p>0?(p<1?'%'+Math.round(p*100):'Gönderildi'):'',X+146,y,13,p<1?MUTE:PALE,600,'right')})})})
   if(t>3&&t<6.4)for(let i=2;i>=0;i--){const f=ease(t,4.8+(2-i)*.2,5.45+(2-i)*.2),P=[[X-132+i*7,Y+50-i*6],[X-235,Y+20],[X-235,Y+130],[X-128,Y+126]],[a,b]=bez(P,f);tile([0,1,2][i],a,b,mix(34,14,f)*o,f<1?1-ease(f,.85,1):0,i*.12+f*5)}
   const a=ease(t,.1,.9),b=ease(t,1.4,2.1),d=ease(t,3.5,4.4);mouse(os,t<1.4?mix(mx+190,mx,a):t<3.5?mix(mx,mx+110,b):mix(mx+110,X+70,d),t<1.4?mix(my+190,my,a):t<3.5?mix(my,my+152,b):mix(my+152,Y+132,d),Math.sin(Math.PI*lin(t,1,1.3))+Math.sin(Math.PI*lin(t,2.45,2.8))+Math.sin(Math.PI*lin(t,4.55,4.9)))}},
}
const NOTE=os=>({win:{x:908,y:588},mac:{x:908,y:42},linux:{x:464,y:44}})[os]
const PANEL=os=>({win:{x:936,y:348},mac:{x:880,y:40},linux:{x:944,y:42}})[os]
/* Bildirim: yer, köşe ve düğme düzeni sisteme göre */
function note(os,x,y,t,a,b,hot){const r=os==='win'?8:18;shade(x,y,352,144,r);box(x,y,352,144,r,K.menu);line(x,y,352,144,r,K.edge);badge(x+38,y+45,42);head(a,x+72,y+34,16);text(b,x+72,y+57,13.5,K.sec);const q=os==='win'?5:os==='mac'?9:17;box(x+16,y+92,152,38,q,K.edge);text('Reddet',x+92,y+111.5,14,INK,600,'center');box(x+184,y+92,152,38,q,hot>.5?'#8fcbff':BLUE);text('Kabul et',x+260,y+111.5,14,'#04101f',700,'center');}
function paint(ctx,cw,ch,os,name,t,renk='koyu'){
 c=ctx;tema(renk);const s=SC[name],tall=cw/ch<1.1,[fx,fy,wide,slim]=s.cam(t,os,tall),want=tall?slim:wide,z=Math.max(cw/W,ch/H,cw/want),vw=cw/z,vh=ch/z,x=Math.max(vw/2,Math.min(W-vw/2,fx)),y=Math.max(vh/2,Math.min(H-vh/2,fy))
 keep(()=>{c.scale(z,z);c.translate(vw/2-x,vh/2-y);s.draw(os,t)})
 const f=Math.max(1-lin(t,0,.25),lin(t,s.d-.3,s.d));if(f>0){c.fillStyle=`rgba(3,8,18,${f*.9})`;c.fillRect(0,0,cw,ch)}
}
