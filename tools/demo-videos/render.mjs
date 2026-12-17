// Original OpenJump artwork. Render with Node and FFmpeg (librsvg + libx264).
// Run from the repository root: node tools/demo-videos/render.mjs [output-directory]
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { join } from 'node:path';
import { tmpdir } from 'node:os';

const rad = Math.PI / 180;
const dir = (a,b) => Math.atan2(b[1]-a[1],b[0]-a[0])/rad;
const along = (a,d,t) => [a[0]+d*Math.cos(t*rad),a[1]+d*Math.sin(t*rad)];
const distance = (a,b) => Math.hypot(b[0]-a[0],b[1]-a[1]);
const add = (a,b) => [a[0]+b[0], a[1]+b[1]];
const phase = (f,lo,hi) => Math.min(1,Math.max(0,(f-lo)/(hi-lo)));
function smooth(f,lo,hi) {
  const x = phase(f,lo,hi);
  return x*x*(3-2*x);
}
// Fixed-length segments. The end points are planted until the toes actually leave the floor.
function joint(a,b,length,side=-1) {
  const half = distance(a,b)/2;
  if (half>length+.001) throw Error('Unreachable pose: '+half+' > '+length);
  return along([(a[0]+b[0])/2,(a[1]+b[1])/2],Math.sqrt(Math.max(0,length**2-half**2)),dir(a,b)+side*90);
}

const skin='#efae81', shade='#ba795b', shorts='#435f87', jade='#18a38a', ink='#203446';
const path = (d,c) => '<path d="'+d+'" fill="'+c+'"/>';
const line = (a,b,c,w) => '<path d="M'+a+'L'+b+'" fill="none" stroke="'+c+'" stroke-width="'+w+'" stroke-linecap="round"/>';
const at = (a,d,art,s=1) => '<g transform="translate('+a+') rotate('+d+') scale('+s+')">'+art+'</g>';
const circle = (a,r,c) => '<circle cx="'+a[0]+'" cy="'+a[1]+'" r="'+r+'" fill="'+c+'"/>';
const rect = (x,y,w,h,r,c) => '<rect x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" rx="'+r+'" fill="'+c+'"/>';
function limb(a,b,r,s,c) {
  const l=distance(a,b);
  return at(a,dir(a,b),path('M0 '+(-r)+' Q'+(l*.4)+' '+(-r-1)+' '+l+' '+(-s)+' A'+s+' '+s+' 0 0 1 '+l+' '+s+' Q'+(l*.5)+' '+(r+1)+' 0 '+r+' A'+r+' '+r+' 0 0 1 0 '+(-r),c));
}
function head(h,angle,female) {
  const hair = female ? circle([-23,-20],12,ink)+line([-25,-11],[-14,-24],'#50c0ac',4)+
    path('M-10 14 Q-27 4 -19 -15 Q-16 -29 4 -26 Q19 -23 18 -10 Q13 -11 9 -16 Q6 -8 -4 -4 L-5 5Z',ink):
    path('M-11 13 Q-27 4 -19 -15 Q-16 -27 4 -27 L19 -28 Q24 -19 17 -14 L4 -10 L0 0 L-7 1Z',ink);
  return at(h,angle,path('M-16 -5 Q-16 -24 2 -23 Q17 -23 18 -5 L22 2 L18 3 Q18 18 11 18 L-1 16 L-12 9Z',skin)+hair+
    circle([-4,2],4,'#e09971')+line([12,-4],[14,-4],'#543a32',1.8));
}
function torso(h,s,n,lean,female) {
  const l=distance(h,s);
  const shirt=female?'M3 -22 Q38 -13 86 -23 Q132 -28 129 1 Q126 27 91 25 Q55 13 3 22Z':'M4 -23 Q36 -18 83 -27 Q133 -29 130 1 Q129 21 111 25 Q40 17 2 23 Z';
  return line(n,s,shade,16)+head(n,lean*.42,female)+at(h,dir(h,s),
    '<g transform="scale('+l/111+' 1)">'+path(shirt,jade)+
    path('M6 9 Q58 4 116 11 Q107 23 90 25 Q56 13 3 22Z','#087568')+
    line([13,-16],[39,-14],'#78e2bd',3)+line([3,-19],[3,19],ink,7)+'</g>');
}
function arm(s,e,w,hand,back=false) {
  const c=back?shade:skin;
  return limb(s,e,10,7.5,c)+limb(e,w,7.5,5,c)+limb(w,hand,6,4.5,c)+
    limb(s,along(s,18,dir(s,e)),14,12,back?'#0c6d62':'#148474')+
    at(s,dir(s,e),line([18,-10],[18,10],'#5ed8b2',3));
}
function leg(h,k,a,pitch,female,back=false) {
  const fabric=back?'#31465e':shorts, c=female?fabric:(back?shade:skin);
  let art=limb(h,k,17,10,c)+limb(k,a,10,6.6,c)+limb(h,along(h,distance(h,k)*.62,dir(h,k)),20,15,fabric);
  art+=line(along(h,5,dir(h,k)-55),along(h,distance(h,k)*.53,dir(h,k)),back?'#476479':'#779bb9',3);
  if(female) art+=at(a,dir(a,k),line([12,-6],[12,6],back?'#54887f':'#65d6b4',3));
  return art+at(a,pitch,path('M-11 -7L6 -9Q10 -1 21 0L36 3Q43 3 42 13L-13 13Q-16 5 -11 -7Z',back?'#91adaa':'#fffefa')+
    line([7,3],[15,1],'#278675',3)+line([-12,12],[41,12],ink,4));
}
function studio(y,art) {
  // A fixed, low-contrast studio. No graphics or shadows under the contact point.
  return '<svg xmlns="http://www.w3.org/2000/svg" width="720" height="1280" viewBox="0 0 360 640">'+
    '<defs><radialGradient id="wash" cx="50%" cy="42%" r="65%"><stop stop-color="#f8fcf9"/><stop offset="1" stop-color="#d8ebe4"/></radialGradient></defs>'+
    rect(0,0,360,640,0,'url(#wash)')+
    rect(0,y+19,360,640-y-19,0,'#c7dfd7')+rect(0,y+19,360,3,0,'#bad6cc')+
    path('M34 '+y+'h292l24 43H10Z','#9ccac0')+
    path('M10 '+(y+43)+'h340v6H10Z','#547e78')+
    line([33,y+34],[327,y+34],'#bce3d6',2)+line([34,y+1],[326,y+1],'#38736a',2)+art+'</svg>';
}

function cmj(f) {
  // 30 intervals at 60 Hz. Toe pivots at takeoff and first contact, then the heel settles.
  const air=phase(f,49,79), lift=4*air*(1-air)*70;
  const flex=smooth(f,14,34)-smooth(f,34,48)+.77*(smooth(f,79,91)-smooth(f,91,110));
  const pitch=29*(smooth(f,43,50)-smooth(f,78,84));
  const toe=[41,-lift];
  const a=add(along(toe,-41,pitch),along([0,0],-12,pitch+90));
  const h=add(a,[-6-48*flex, -186+67*flex]);
  const k=joint(h,a,94), lean=4+31*flex, s=along(h,111,-90+lean);
  const n=along(s,43,-85+lean*.53);
  const wrist=add(h,[-6,-15]), elbow=joint(s,wrist,55,1);
  const body=at([11,0],0,leg(h,k,a,pitch,true,true))+torso(h,s,n,lean,true)+
    leg(h,k,a,pitch,true)+arm(s,elbow,wrist,add(h,[11,-2]));
  return studio(534,at([163,534],0,body,1.08));
}
function plate(p) {
  // 45 cm at 176 px/m. A continuous outer contour and asymmetric, textured hub for KLT.
  let art=circle([0,0],43.5,'#f9fcfa')+circle([0,0],39.6,'#162a3d')+
    circle([0,0],35,'#23394b')+circle([0,0],33.6,'#253c52');
  for(let i=0;i<6;i++)art+=at([0,0],60*i,
    line([12,0],[32,0],'#456075',2.4)+circle([24,0],2.2,i===0?'#64dfb7':'#c6d5e0'));
  art+=circle([0,0],15,'#99afbd')+circle([0,0],13.5,'#465f77')+
    circle([0,0],7,'#182c3f')+circle([0,0],4.7,'#d7e5e9')+circle([0,0],2.4,'#3b546a');
  return at(p,0,art);
}
function squat(f) {
  let bend=0;
  for(const [start,bottom,lockout] of [[25,84,124],[146,205,248],[276,335,388]])
    bend+=smooth(f,start,bottom)-smooth(f,bottom,lockout);
  const a=[176,502], bar=[186+2*Math.sin(bend*Math.PI),259+96*bend];
  const s=add(bar,[10,5]), lean=14+22*bend;
  const h=along(s,90,90+lean), k=joint(h,a,75.5);
  const n=along(s,43,-70+lean*.45), w=add(bar,[-4,5]);
  const elbow=along(s,56,110+lean*.43);
  const athlete=at([12,0],0,leg(h,k,a,0,false,true))+torso(h,s,n,lean,false)+
    leg(h,k,a,0,false)+arm(s,elbow,w,bar)+plate(bar);
  return studio(516,athlete);
}
// Front view. The body translates as one unit. Grips are fixed to the bar.
// 200 px/m: the yellow belt pins are 50 px apart (25 cm) and the buckle moves 54 cm.
function pullUp(f) {
  let lift=0;
  for(const [start,top,bottom] of [[24,69,125],[151,207,265],[290,354,409]])
    lift+=smooth(f,start,top)-smooth(f,top+6,bottom);
  const y=224-108*lift;
  let art='';
  for(const side of [-1,1]) {
    const s=[38*side,-98], w=[83*side,14-y], e=joint(s,w,60.5,side);
    const h=[18*side,17], k=[30*side,107], a=[19*side,196];
    art+=arm(s,e,w,[83*side,-y])+limb(h,k,17,11,skin)+limb(k,a,11,7,skin)+
      limb(h,[25*side,71],19,16,shorts)+line([31*side,24],[37*side,70],'#7799ba',3)+
      at(a,-12*side,rect(-10,-5,20,26,8,'#fffefa')+
      line([-7,5],[7,5],'#388478',3)+line([-7,19],[7,19],ink,4));
  }
  art+=rect(-32,0,64,39,9,shorts)+line([0,-127],[0,-105],shade,22)+
    path('M-39 -110 Q-45 -96 -39 -74 L-30 -29 L-33 2 H33 L30 -29 L39 -74 Q45 -96 39 -110 L13 -116 Q0 -99 -13 -116 Z',jade);
  for(const side of [-1,1])art+=line([33*side,-83],[24*side,-15],'#087568',6)+
    line([19*side,-110],[35*side,-105],'#5ed8b2',3)+circle([18*side,-135],4,skin);
  art+=rect(-18,-155,36,36,15,skin)+path('M-19 -137 Q-25 -166 -4 -161 Q8 -160 19 -164 Q24 -155 18 -151 L19 -137 L14 -149 Q-4 -145 -14 -150 Z',ink)+
    circle([-7,-137],1.8,ink)+circle([7,-137],1.8,ink)+line([-3,-126],[3,-126],shade,1.5);
  for(const side of [-1,1]) {
    const top=[25*side,9],end=[0,73];
    art+=line(top,end,ink,5)+line(top,end,'#9bafbf',2);
  }
  art+=rect(-16,77,32,34,4,ink)+rect(-10,80,20,28,3,'#405974')+circle([0,74],7,ink)+circle([0,74],3,'#b1c6ce')+
    rect(-37,-13,74,26,5,ink)+rect(-34,-10,68,20,3,'#455d71');
  for(const side of [-1,1])art+=circle([25*side,0],7,ink)+circle([25*side,0],4.7,'#ffd267');
  art+=rect(-10,-9,20,18,3,'#f9fcff')+rect(-7,-6,14,12,2,ink)+rect(-2,-2,4,4,1,'#fafcff');
  let rig=at([0,y],0,art)+line([-144,0],[144,0],ink,13)+line([-144,-2],[144,-2],'#627e92',7);
  for(const side of [-1,1]) {
    const x=83*side;
    rig+=rect(x-10,-9,20,14,5,skin)+line([x-3,-7],[x-3,1],shade,1.6)+line([x+3,-7],[x+3,1],shade,1.6)+rect(140*side-5,-13,10,26,4,ink);
  }
  return studio(563,at([180,91],0,rig));
}

const output=process.argv[2]??'app/src/main/res/raw';
mkdirSync(output,{recursive:true});
for(const [name,count,draw] of [['cmj',120,cmj],['encoder_squat',420,squat],['encoder_pullup',420,pullUp]]){
  if(process.argv[3] && process.argv[3]!==name)continue;
  const frames=mkdtempSync(join(tmpdir(),'openjump-'));
  try {
    for(let i=0;i<count;i++)writeFileSync(join(frames,i+'.svg'),draw(i));
    execFileSync('ffmpeg',['-v','error','-y','-framerate','60','-i',join(frames,'%d.svg'),
      '-vf','scale=360:640:flags=lanczos,format=yuv420p','-an','-c:v','libx264','-preset','slow',
      '-crf','22','-threads','2','-bf','0','-g','30','-movflags','+faststart',join(output,'demo_'+name+'_sample.mp4')]);
  } finally { rmSync(frames,{recursive:true,force:true}); }
}
