const {crearDetector}=require('../detector.js');
let sd=7;const R=()=>(sd=(sd*16807)%2147483647)/2147483647, N=()=>Math.sqrt(-2*Math.log(R()))*Math.cos(6.283*R());
const S=Math.sin,P=2*Math.PI;
// each: t -> {g,a,w}
const up=(d,tilt)=>[0,9.81*Math.cos(tilt),9.81*Math.sin(tilt)];
const mk=(base,lin,w,noise)=>t=>{const l=lin(t);return{a:l,g:base.map((b,i)=>b+l[i]+N()*noise),w:w(t)}};
const z3=()=>[0,0,0], tremW=()=>[N()*.03,N()*.03,N()*.03];
const step=(f,A,h)=>t=>[0.3*A*S(P*f/2*t),A*S(P*f*t)+h*A*S(2*P*f*t+1),.3*A*S(P*f*t+.5)];
const road=(t)=>{const e=(t%20<4)?1.5:(t%20>14&&t%20<17)?-2:0;return [N()*.25,N()*.3+.15*S(P*11*t),e+N()*.25]};
const cases={
 'andar en mano':[mk(up(0,.8),step(1.8,2,.3),()=>[.3*S(P*1.8*0),.2,.1],.1),'andar'],
 'andar lento':[mk(up(0,.8),step(1.5,1.6,.3),()=>[.1,.2,.1],.1),'andar'],
 'andar bolsillo':[mk([1,-9.7,1],step(1.9,4,.5),()=>[1,.5,.5],.4),'andar'],
 'correr':[mk([1,-9.7,1],step(2.7,11,.3),()=>[2,1,1],1),'correr'],
 'correr suave':[mk(up(0,.5),step(2.5,8.5,.2),()=>[1,1,1],.6),'correr'],
 'coche':[mk(up(0,.8),road,tremW,.03),'vehiculo'],
 'tren suave':[mk(up(0,.2),t=>[N()*.2,N()*.2,N()*.2+((t%40)<8?.9:0)],tremW,.03),'vehiculo'],
 'tumbado boca arriba':[mk([0,6.5,-7.3],z3,tremW,.06),'tumbado'],
 'tumbado, casi vertical':[mk([0,8.7,-4.5],z3,tremW,.08),'tumbado'],
 'mesa boca arriba':[mk([0,0,9.81],z3,()=>[0,0,0],.012),null],
 'mesa boca abajo':[mk([0,0,-9.81],z3,()=>[0,0,0],.012),null],
 'sentado usando':[mk(up(0,.8),t=>[.05*S(3*t),.05*S(5*t),0],()=>[N()*.1,N()*.1,0],.07),null],
};
let bad=0;
for(const hz of [60,20]) for(const [n,[f,exp]] of Object.entries(cases)){
 const d=crearDetector();let nt=.5,first=null,ok=0,tot=0,c={};
 for(let t=0;t<60;t+=1/hz){const s=f(t);d.push(t,s.g,s.a,s.w);if(t>=nt){nt+=.5;const e=d.tick(t);if(e===exp&&first===null)first=t;if(t>20){tot++;ok+=e===exp;c[e]=(c[e]||0)+1}}}
 const pass=ok/tot>.95;bad+=!pass;console.log(pass?'OK ':'MAL',hz+'Hz',n,'1ª',first?.toFixed(1),JSON.stringify(c),pass?'':JSON.stringify(d.datos()));
}
// transición
const d=crearDetector(),seq=['andar en mano','sentado usando','coche','andar bolsillo','tumbado boca arriba'];let nt=.5,o=[],l;
for(let t=0;t<150;t+=1/60){const s=cases[seq[Math.floor(t/30)]][0](t);d.push(t,s.g,s.a,s.w);if(t>=nt){nt+=.5;const e=d.tick(t);if(e!==l)o.push(t.toFixed(1)+':'+e);l=e}}
console.log(o.join('  '));
// GPS: autobús con baches rítmicos a 50 km/h; corredor a 5 m/s
for(const [n,v,x] of [['andar en mano',14,'vehiculo'],['correr',5,'correr']]){const d=crearDetector();let nt=.5,e;for(let t=0;t<30;t+=1/60){const s=cases[n][0](t);d.push(t,s.g,s.a,s.w);if(t>=nt){nt+=.5;d.velocidad(t,v,10);e=d.tick(t)}}console.log('GPS',n,v,e);bad+=e!==x}
// Android dice "vehículo": móvil quieto en la mano sí lo es; andando, no
for(const [n,x] of [['sentado usando','vehiculo'],['andar en mano','andar']]){const d=crearDetector();let nt=.5,e;for(let t=0;t<30;t+=1/60){const s=cases[n][0](t);d.push(t,s.g,s.a,s.w);if(t>=nt){nt+=.5;d.actividad(t,'vehiculo',90);e=d.tick(t)}}console.log('Android',n,e);bad+=e!==x}
// corte de sensores
console.log('sin datos ->',d.tick(155));process.exit(bad?1:0)
