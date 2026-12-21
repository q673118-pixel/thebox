//! TheBox native engine. Rust owns simulation state, physics, thermal and reaction passes.
//! Kotlin is the Android/UI shell; JNI handles are serialized by a global mutex.

use jni::objects::{JIntArray, JFloatArray, JObject};
use jni::sys::{jint, jintArray, jlong};
use jni::JNIEnv;
use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Mutex, OnceLock};

const MAX_CELLS: usize = 500_000;
const AMBIENT: f32 = 20.0;
static NEXT_HANDLE: AtomicU64 = AtomicU64::new(1);
static WORLDS: OnceLock<Mutex<HashMap<u64, World>>> = OnceLock::new();
fn worlds() -> &'static Mutex<HashMap<u64, World>> { WORLDS.get_or_init(|| Mutex::new(HashMap::new())) }

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Phase { Solid, Powder, Liquid, Gas, Energy }
#[derive(Clone, Copy)]
struct Material { phase: Phase, density: f32, viscosity: f32, mobility: f32, heat: f32, conductivity: f32, color: u32, flammable: bool, ignition: f32 }

// Stable IDs mirror MaterialCatalog and IndustrialMaterialCatalog. Unknown IDs are immovable,
// preserving forward compatibility for scene files containing newer catalog entries.
fn material(id: i32) -> Material {
    let phase = match id {
        2 | 7..=30 => Phase::Powder,
        3 | 31..=54 | 125..=140 | 179 => Phase::Liquid,
        4 | 88..=106 => Phase::Gas,
        6 | 107..=120 | 186 => Phase::Energy,
        1 | 5 | 55..=87 | 121..=124 | 141..=178 | 180..=185 => Phase::Solid,
        _ => Phase::Solid,
    };
    let (density, viscosity, heat, conductivity, color): (f32, f32, f32, f32, u32) = match id {
        1 => (2.6,0.5,0.84,0.22,0xff858b9b), 2 => (1.6,0.5,0.84,0.035,0xffffc15a),
        3 => (1.0,0.10,4.18,0.60,0xff238dff), 4 => (0.001,0.5,1.0,0.02,0xffb7c6e5),
        5 => (0.7,0.5,1.7,0.16,0xff9a623d), 6 => (0.0,0.5,1.0,0.0,0xffff6338),
        7..=30 => (if id==16||id==28 {0.72} else {1.1},0.5,0.9,0.04,0xff9a958d),
        31..=54 => (if id==32 {2.8} else {1.0}, if id==31 {0.30} else {0.55},2.0,0.16,0xffb98b35),
        55..=87 => (if id==57 {2.5} else {2.0},0.5,0.8,0.4,0xff9aa5b0),
        88..=106 => (0.0012,0.5,1.0,0.015,0xffaeb9c9),
        121..=124 => (2.5,0.5,0.8,0.1,0xff91a77a),
        125..=140 => (if id==136||id==137 {0.001} else {0.9},0.4,2.0,0.1,0xffb77b42),
        141..=178 => (2.0,0.5,0.8,0.2,0xff9299a4),
        179 => (2.8,0.8,0.84,0.72,0xffff5a18),
        180..=185 => (2.0,0.5,0.8,0.25,0xff8995a3),
        186 => (0.0,0.5,1.0,0.0,0xffa6d45d),
        _ => (1.0,0.5,1.0,0.1,0xff808080),
    };
    let mobility = match phase {
        Phase::Powder => (0.96 - density * 0.055).clamp(0.55,0.96),
        Phase::Liquid => if id==3 {1.0} else {(0.995 - viscosity*0.24).clamp(0.42,0.995)},
        Phase::Gas => 0.96,
        _ => 0.0,
    };
    let flammable = matches!(id,5|16|17|26|27|28|31|46|47|63|64|72|74|75|82..=85|126..=128|136|137|151|157..=162);
    let ignition = match id { 17=>230.0, 31|126=>260.0, 46|157|158=>210.0, 47|151=>280.0, 5=>300.0, 16|28|72=>340.0, 74|75=>230.0, 63|64=>320.0, 82|84|85|160|162=>250.0, 83|159=>280.0, 136=>300.0, 137=>290.0, _=>320.0 };
    Material { phase,density,viscosity,mobility,heat,conductivity,color,flammable,ignition }
}

#[derive(Debug)]
struct World { width:usize,height:usize,ids:Vec<i32>,temps:Vec<f32>,ages:Vec<i32>,tick:u64,rng:u64,rgba:Vec<i32> }
impl World {
 fn new(w:usize,h:usize)->Option<Self>{let n=w.checked_mul(h)?;if w==0||h==0||n>MAX_CELLS{return None}Some(Self{width:w,height:h,ids:vec![0;n],temps:vec![AMBIENT;n],ages:vec![0;n],tick:0,rng:0x9e3779b97f4a7c15,rgba:vec![0xff24282f_u32 as i32;n]})}
 fn rand(&mut self)->u32{self.rng^=self.rng<<13;self.rng^=self.rng>>7;self.rng^=self.rng<<17;self.rng as u32}
 fn chance(&mut self,p:f32)->bool{(self.rand() as f64/ u32::MAX as f64)<p as f64}
 fn idx(&self,x:usize,y:usize)->usize{y*self.width+x}
 fn swap(&mut self,a:usize,b:usize){self.ids.swap(a,b);self.temps.swap(a,b);self.ages.swap(a,b);}
 fn can_displace(&self,target:i32,mover:i32)->bool{if target==0{return true}let a=material(mover);let b=material(target);match b.phase{Phase::Gas=>matches!(a.phase,Phase::Powder|Phase::Liquid),Phase::Powder|Phase::Liquid=>matches!(a.phase,Phase::Powder|Phase::Liquid)&&a.density>b.density,_=>false}}
 fn gas_displace(&self,target:i32,id:i32,dy:i32)->bool{if target==0{return true}let a=material(id);let b=material(target);match b.phase{Phase::Gas=>if dy>0{a.density>b.density}else{a.density<b.density},Phase::Liquid|Phase::Powder=>dy<0&&a.density<b.density,_=>false}}
 fn step(&mut self){
  self.tick=self.tick.saturating_add(1);
  // Powder and liquid movement: one vertical cell maximum per tick.
  for y in (0..self.height.saturating_sub(1)).rev(){let rev=self.rand()&1==0;for n in 0..self.width{let x=if rev{n}else{self.width-1-n};let i=self.idx(x,y);let id=self.ids[i];if id<=0{continue}let m=material(id);
   if !matches!(m.phase,Phase::Powder|Phase::Liquid)||!self.chance(m.mobility){continue}
   if y>0&&m.phase==Phase::Liquid{let a=i-self.width;let above=material(self.ids[a]);if above.phase==Phase::Liquid&&m.density<above.density{self.swap(i,a);continue}}
   let below=i+self.width;if self.can_displace(self.ids[below],id){self.swap(i,below);continue}
   let first=if self.rand()&1==0{-1isize}else{1};
   let mut moved=false;
   for dx in [first,-first]{let nx=x as isize+dx;if nx>=0&&nx<self.width as isize{let j=below as isize+dx;if self.can_displace(self.ids[j as usize],id){self.swap(i,j as usize);moved=true;break}}}
   if moved||m.phase==Phase::Powder||self.ids[i]!=id{continue}
   let spread=(1.0+(1.0-m.viscosity)*5.0) as usize;let chance=(0.98-m.viscosity*0.70).clamp(0.2,0.98);
   for dir in [first,-first]{let mut cx=x as isize;for _ in 0..spread{let nx=cx+dir;if nx<0||nx>=self.width as isize{break}let j=y*self.width+nx as usize;let tid=self.ids[j];if !self.can_displace(tid,id)|| (tid==0&&!self.chance(chance)){break}self.swap((y*self.width+cx as usize),j);cx=nx;if tid!=0{break}}if cx!=x as isize{break}}
  }}
  // Gas rises or settles according to relative density.
  for pass in 0..2{let ys:Vec<usize>=if pass==0{(1..self.height).collect()}else{(0..self.height.saturating_sub(1)).rev().collect()};for y in ys{for n in 0..self.width{let x=if self.rand()&1==0{n}else{self.width-1-n};let i=self.idx(x,y);let id=self.ids[i];if id<=0||material(id).phase!=Phase::Gas{continue}let m=material(id);let dy=if m.density<=0.0012{-1isize}else{1};if (dy<0&&pass!=0)||(dy>0&&pass!=1){continue}let ny=y as isize+dy;if ny<0||ny>=self.height as isize{continue}let first=if self.rand()&1==0{-1isize}else{1};let mut candidates=Vec::new();let nx=x as isize+first;if nx>=0&&nx<self.width as isize{candidates.push(ny as usize*self.width+nx as usize)}candidates.push(ny as usize*self.width+x);let nx2=x as isize-first;if nx2>=0&&nx2<self.width as isize{candidates.push(ny as usize*self.width+nx2 as usize)}let mut did=false;for j in candidates{if self.gas_displace(self.ids[j],id,dy as i32){self.swap(i,j);did=true;break}}if !did&&self.chance(0.24){let j=(x as isize+first);if j>=0&&j<self.width as isize&&self.gas_displace(self.ids[y*self.width+j as usize],id,0){self.swap(i,y*self.width+j as usize)}}}}}
  self.fire_pass();
  self.thermal_pass();
  self.reaction_pass();
  self.mixing_pass();
  self.hydrostatic_pass();
  self.cooling_pass();
  self.industrial_pass();
  for i in 0..self.ids.len(){if self.ids[i]!=0&&self.ages[i]<i32::MAX{self.ages[i]+=1}}
  self.render();
 }
 fn fire_pass(&mut self){for y in (1..self.height).rev(){for x in 0..self.width{let i=self.idx(x,y);if self.ids[i]!=6{continue}let side=if self.rand()&1==0{-1isize}else{1};let up=i-self.width;let diag=x as isize+side;let target=if diag>=0&&diag<self.width as isize&&self.ids[(up as isize+side) as usize]==0&&self.chance(0.62){Some((up as isize+side) as usize)}else if self.ids[up]==0{Some(up)}else if diag>=0&&diag<self.width as isize&&self.ids[(i as isize+side) as usize]==0&&self.chance(0.35){Some((i as isize+side) as usize)}else{None};if let Some(j)=target{self.swap(i,j)}}}}
 fn thermal_pass(&mut self){let mut d=vec![0.0f32;self.ids.len()];for y in 0..self.height{for x in 0..self.width{let i=self.idx(x,y);let id=self.ids[i];if id<=0{continue}let a=material(id);for j in [if x+1<self.width{Some(i+1)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten(){let b_id=self.ids[j];if b_id<=0{continue}let b=material(b_id);if a.conductivity<=0.0||b.conductivity<=0.0{continue}let k=2.0*a.conductivity*b.conductivity/(a.conductivity+b.conductivity);let q=((self.temps[j]-self.temps[i])*k*0.035).clamp(-1.5,1.5);d[i]+=q/a.heat;d[j]-=q/b.heat}
   let mut faces=0;if x==0||self.ids[i-1]==0{faces+=1}if x+1==self.width||self.ids[i+1]==0{faces+=1}if y==0||self.ids[i-self.width]==0{faces+=1}if y+1==self.height||self.ids[i+self.width]==0{faces+=1}d[i]+=((AMBIENT-self.temps[i])*a.conductivity*faces as f32*0.0008/a.heat).clamp(-0.45,0.45)
  }}for i in 0..self.ids.len(){if self.ids[i]!=0{self.temps[i]=(self.temps[i]+d[i]).max(-273.15)}}}
 fn reaction_pass(&mut self){let w=self.width;for i in (0..self.ids.len()).rev(){let id=self.ids[i];if id==0{continue}let x=i%w;let y=i/w;
  if id==3&&self.temps[i]<=0.0{self.ids[i]=55;self.temps[i]=0.0;self.ages[i]=0;continue}
  if id==3&&self.temps[i]>=100.0{self.ages[i]=self.ages[i].saturating_add(1);if self.ages[i]>=5{self.ids[i]=4;self.temps[i]=100.0;self.ages[i]=0}continue}
  if id==4&&self.temps[i]<85.0{self.ids[i]=3;self.temps[i]=85.0;self.ages[i]=0;continue}
  if id==55&&self.temps[i]>0.0{self.ids[i]=3;self.temps[i]=0.0;self.ages[i]=0;continue}
  if id==4&&self.temps[i]<85.0{self.ids[i]=3;self.temps[i]=85.0;self.ages[i]=0;continue}
  if id==121{if self.neighbor_has(i,3)||self.neighbor_pipe_flow(i){self.ages[i]=0;self.temps[i]=(self.temps[i]-1.2).max(20.0)}else if self.neighbor_has(i,182){self.ages[i]=0;self.temps[i]=(self.temps[i]+3.5).min(220.0)}else{self.ages[i]=(self.ages[i]+1).min(100);self.temps[i]=(self.temps[i]+0.35).min(220.0);if self.ages[i]>=100{self.ids[i]=179;self.ages[i]=0;self.temps[i]=220.0}}continue}
  if id==179{if self.neighbor_has(i,3)||self.neighbor_pipe_flow(i){self.ids[i]=180;self.ages[i]=0;self.temps[i]=45.0;continue}self.ages[i]=self.ages[i].saturating_add(1);if self.ages[i]>48{self.ids[i]=0;self.ages[i]=0;self.temps[i]=AMBIENT;continue}if self.ages[i]<=24{let dirs:[(isize,isize);8]=[(0,-1),(1,-1),(1,0),(1,1),(0,1),(-1,1),(-1,0),(-1,-1)];for (dx,dy) in dirs{let nx=x as isize+dx;let ny=y as isize+dy;if nx>=0&&ny>=0&&nx<self.width as isize&&ny<self.height as isize{let j=ny as usize*self.width+nx as usize;if self.ids[j]==0{self.ids[j]=186;self.temps[j]=900.0;self.ages[j]=0}}}}continue}
  if id==186{self.ages[i]=self.ages[i].saturating_add(1);self.temps[i]=(900.0-self.ages[i] as f32*8.8).max(20.0);if self.ages[i]>=100{self.ids[i]=0;self.ages[i]=0;self.temps[i]=AMBIENT}continue}
  if id==6{if self.ages[i]>=18{self.ids[i]=0;self.temps[i]=AMBIENT;self.ages[i]=0;continue}self.temps[i]=self.temps[i].max(620.0);continue}
  let m=material(id);if m.flammable&&self.temps[i]>=m.ignition{self.ages[i]=self.ages[i].saturating_add(1);self.temps[i]=(self.temps[i]+(620.0-self.temps[i])*0.035).min(760.0);if self.ages[i]%12==0{self.spawn_smoke(x,y)}if self.ages[i]>=match id{5=>92,16|28|72=>110,31|126=>72,46|157|158=>65,74=>58,75|17|84|162=>30,_=>80}{self.ids[i]=match id{5|47|63|82|83|159|161=>28,16|26|27|28|72|74|75|84|85|151|160|162=>8,_=>0};self.temps[i]=AMBIENT;self.ages[i]=0}else if self.chance(0.03){self.spawn_fire(x,y)}}
  // Local flame ignition and heat transfer.
  if id!=6&&self.temps[i]>0.0{let mut hot=false;for j in [if x>0{Some(i-1)}else{None},if x+1<w{Some(i+1)}else{None},if y>0{Some(i-w)}else{None},if y+1<self.height{Some(i+w)}else{None}].into_iter().flatten(){if self.ids[j]==6||self.temps[j]>450.0{hot=true;break}}if hot&&m.flammable{self.temps[i]=(self.temps[i]+12.0).min(900.0)}}
 }}
 fn spawn_smoke(&mut self,x:usize,y:usize){if y==0{return}let i=(y-1)*self.width+x;if self.ids[i]==0{self.ids[i]=88;self.temps[i]=AMBIENT+20.0;self.ages[i]=0}}
 fn spawn_fire(&mut self,x:usize,y:usize){let i=if y>0{(y-1)*self.width+x}else{return};if self.ids[i]==0{self.ids[i]=6;self.temps[i]=620.0;self.ages[i]=0}}
 fn mixing_pass(&mut self){for y in 0..self.height{for x in 0..self.width{let i=self.idx(x,y);let a=self.ids[i];if !matches!(a,3|36|37|38|39|48|164){continue}for j in [if x+1<self.width{Some(i+1)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten(){let b=self.ids[j];let product=match (a.min(b),a.max(b)){(3,37)=>Some(37),(3,38)=>Some(38),(3,39)=>Some(39),(3,48)|(36,48)|(37,48)=>Some(48),(3,164)=>Some(164),_=>None};if let Some(p)=product{let t=(self.temps[i]+self.temps[j])*0.5;self.ids[i]=p;self.ids[j]=p;self.temps[i]=t;self.temps[j]=t;self.ages[i]=0;self.ages[j]=0}}}}}
 fn neighbor_pipe_flow(&self,i:usize)->bool{let x=i%self.width;let y=i/self.width;[if x>0{Some(i-1)}else{None},if x+1<self.width{Some(i+1)}else{None},if y>0{Some(i-self.width)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten().any(|j|self.ids[j]==178&&self.ages[j]>0)}
 fn hydrostatic_pass(&mut self){let mut visited=vec![false;self.ids.len()];let mut queue=Vec::new();for start in 0..self.ids.len(){if self.ids[start]!=3||visited[start]{continue}queue.clear();queue.push(start);visited[start]=true;let mut head=0;while head<queue.len(){let i=queue[head];head+=1;let x=i%self.width;let y=i/self.width;for j in [if x>0{Some(i-1)}else{None},if x+1<self.width{Some(i+1)}else{None},if y>0{Some(i-self.width)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten(){if self.ids[j]==3&&!visited[j]{visited[j]=true;queue.push(j)}}}
  let surface=queue.iter().map(|i|i/self.width).min().unwrap_or(0);let mut candidate=None;for &i in &queue{let x=i%self.width;let y=i/self.width;if y<=surface||y==0{continue}let above=i-self.width;if self.ids[above]!=0{continue}let left=x==0||self.ids[above-1]!=0;let right=x+1==self.width||self.ids[above+1]!=0;if left&&right{let bottom=(y..self.height).take_while(|yy|self.ids[yy*self.width+x]==3).last().unwrap_or(y);let supply=if x>0&&self.ids[bottom*self.width+x-1]==3{Some(bottom*self.width+x-1)}else if x+1<self.width&&self.ids[bottom*self.width+x+1]==3{Some(bottom*self.width+x+1)}else{None};if let Some(s)=supply{candidate=Some((x,y,bottom,s));break}}}
  if let Some((x,top,bottom,supply))=candidate{for y in top..=bottom{let from=y*self.width+x;let to=from-self.width;self.ids[to]=3;self.temps[to]=self.temps[from];self.ages[to]=self.ages[from]}let last=bottom*self.width+x;self.temps[last]=self.temps[supply];self.ages[last]=self.ages[supply];self.ids[supply]=0;self.temps[supply]=AMBIENT;self.ages[supply]=0}
 }}
 fn cooling_pass(&mut self){let mut visited=vec![false;self.ids.len()];let mut queue=Vec::new();for i in 0..self.ids.len(){if self.ids[i]!=181||!self.neighbor_has(i,3){continue}let x=i%self.width;let y=i/self.width;for start in [if x>0{Some(i-1)}else{None},if x+1<self.width{Some(i+1)}else{None},if y>0{Some(i-self.width)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten(){if self.ids[start]!=178||visited[start]{continue}queue.clear();queue.push(start);visited[start]=true;let mut head=0;while head<queue.len(){let p=queue[head];head+=1;let px=p%self.width;let py=p/self.width;for n in [if px>0{Some(p-1)}else{None},if px+1<self.width{Some(p+1)}else{None},if py>0{Some(p-self.width)}else{None},if py+1<self.height{Some(p+self.width)}else{None}].into_iter().flatten(){if self.ids[n]==178&&!visited[n]{visited[n]=true;queue.push(n)}}}}}
  for i in 0..self.ids.len(){if self.ids[i]==178{self.ages[i]=if visited[i]{1}else{0}}}
 }
 fn adjacent_matching(&self,i:usize,ids:&[i32])->Option<usize>{let x=i%self.width;let y=i/self.width;[if x>0{Some(i-1)}else{None},if x+1<self.width{Some(i+1)}else{None},if y>0{Some(i-self.width)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten().find(|j|ids.contains(&self.ids[*j]))}
 fn industrial_pass(&mut self){
  for i in 0..self.ids.len(){match self.ids[i]{
   182=>{let source=self.adjacent_matching(i,&[121,179]);let water=self.adjacent_matching(i,&[3]);if let (Some(src),Some(w))=(source,water){let q1=(((self.temps[src]-self.temps[i])/(1.0/0.12+1.0/0.72))*0.02).clamp(0.0,0.30);self.temps[src]-=q1/0.12;self.temps[i]+=q1/0.72;let q2=(((self.temps[i]-self.temps[w])/(1.0/0.72+1.0/4.18))*0.05).clamp(0.0,0.30);self.temps[i]-=q2/0.72;self.temps[w]+=q2/4.18;if q1>0.0&&q2>0.0{self.ages[i]=self.ages[i].saturating_add(1)}else{self.ages[i]=0}}else{self.ages[i]=0}}
   183=>{if let Some(steam)=self.adjacent_matching(i,&[4]){if self.temps[steam]>=92.0{if let Some(cond)=self.adjacent_matching(i,&[185]){if self.temps[cond]<=45.0{let exhaust=self.temps[steam];self.ids[steam]=3;self.temps[steam]=35.0;self.ages[steam]=0;self.temps[cond]=(self.temps[cond]+((exhaust-35.0)*0.01).min(0.65)).min(80.0);self.ages[i]=self.ages[i].saturating_add(1)}}}}}
   184=>{if let Some(turbine)=self.adjacent_matching(i,&[183]){if self.ages[turbine]>0&&self.ages[i]<1_000_000{self.ages[turbine]-=1;self.ages[i]+=1}}}
   185=>{let x=i%self.width;let y=i/self.width;for j in [if x>0{Some(i-1)}else{None},if x+1<self.width{Some(i+1)}else{None},if y>0{Some(i-self.width)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten(){if self.ids[j]==3&&self.temps[i]>self.temps[j]{let q=((self.temps[i]-self.temps[j])*0.55).clamp(0.0,2.0);self.temps[i]-=q*0.7;self.temps[j]+=q*0.3}}if self.temps[i]<=45.0{if let Some(steam)=self.adjacent_matching(i,&[4]){self.ids[steam]=3;self.temps[steam]=35.0;self.ages[steam]=0}}}
   _=>{}
  }}
 }
 fn neighbor_has(&self,i:usize,id:i32)->bool{let x=i%self.width;let y=i/self.width;[if x>0{Some(i-1)}else{None},if x+1<self.width{Some(i+1)}else{None},if y>0{Some(i-self.width)}else{None},if y+1<self.height{Some(i+self.width)}else{None}].into_iter().flatten().any(|j|self.ids[j]==id)}
 fn render(&mut self){
  for i in 0..self.ids.len(){
   let id=self.ids[i];if id==0{self.rgba[i]=0xff24282f_u32 as i32;continue}
   let m=material(id);let x=i%self.width;let y=i/self.width;
   let grain=((x.wrapping_mul(17)+y.wrapping_mul(31)+id as usize*13)^((x.wrapping_mul(y))<<1))&31;
   let broad=((x/3*7+y/3*11+id as usize*5)&15) as f32;
   let fine=((x*3+y*5+id as usize)&7) as f32;
   let mut c=m.color;
   let shade=match m.phase{
    Phase::Powder=>0.91+(((grain as f32+broad) as usize)&7) as f32*0.014,
    Phase::Liquid=>{let ripple=((x/4+y/2+broad as usize)&7);match ripple{0=>1.13,1|2=>1.04,3|4|5=>0.96,_=>0.88}},
    Phase::Gas=>0.94+(((broad+fine) as usize)&7) as f32*0.012,
    Phase::Solid=>{let facet=(x/3*5+y/3*7+id as usize)&7;0.88+facet as f32*0.025},
    Phase::Energy=>1.0,
   };
   let mut channels=[((c>>16)&255) as f32,((c>>8)&255) as f32,(c&255) as f32];
   for v in &mut channels{*v=(*v*shade).clamp(0.0,255.0)}
   if id==178&&self.ages[i]>0{let pulse=(x+y)&3;let blend=0.62;let target=[85.0,201.0,240.0];for k in 0..3{channels[k]=channels[k]*(1.0-blend)+target[k]*blend;if pulse==0{channels[k]=(channels[k]*1.12).min(255.0)}}}
   if id==181{let f=if (x+y)&3==0{1.18}else{0.94+fine*0.008};for v in &mut channels{*v=(*v*f).min(255.0)}}
   if id==182{let f=if (self.ages[i]+x as i32+y as i32)&7<3{1.12}else{0.96};for v in &mut channels{*v=(*v*f).min(255.0)}}
   if id==183{let t=(self.ages[i].clamp(0,24) as f32/24.0);for k in 0..3{channels[k]=channels[k]*0.55+[101.0,217.0,242.0][k]*(0.45*t)}}
   if id==184{let t=(self.ages[i].clamp(0,40) as f32/40.0);for k in 0..3{channels[k]=channels[k]*(1.0-0.55*t)+[141.0,255.0,182.0][k]*(0.55*t)}}
   if id==185{for k in 0..3{channels[k]=channels[k]*0.62+[114.0,203.0,239.0][k]*0.38}}
   if id==6{let f=(grain*3+self.ages[i] as usize*5+x*11)&31;let col=if f<3{[255.0,249.0,196.0]}else if f<8{[255.0,212.0,91.0]}else if f<16{[255.0,152.0,45.0]}else if f<25{[239.0,84.0,37.0]}else{[185.0,47.0,29.0]};channels=col}
   let t=self.temps[i];if t>90.0{let a=((t-90.0)/900.0).clamp(0.0,0.42);let hot=[255.0,100.0,46.0];for k in 0..3{channels[k]=channels[k]*(1.0-a)+hot[k]*a}}else if t<0.0{let a=(-t/180.0).clamp(0.0,0.28);let cold=[117.0,191.0,255.0];for k in 0..3{channels[k]=channels[k]*(1.0-a)+cold[k]*a}}
   c=0xff000000|((channels[0] as u32)<<16)|((channels[1] as u32)<<8)|(channels[2] as u32);self.rgba[i]=c as i32;
  }
 }
}

fn handle(h:jlong)->Option<u64>{if h<=0{None}else{Some(h as u64)}}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeCreateWorld(_e:JNIEnv,_o:JObject,w:jint,h:jint)->jlong{let Some(world)=World::new(w as usize,h as usize)else{return 0};let id=NEXT_HANDLE.fetch_add(1,Ordering::Relaxed);if let Ok(mut m)=worlds().lock(){m.insert(id,world);id as jlong}else{0}}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeDestroyWorld(_e:JNIEnv,_o:JObject,h:jlong){if let Some(id)=handle(h){if let Ok(mut m)=worlds().lock(){m.remove(&id);}}}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeSetCell(_e:JNIEnv,_o:JObject,h:jlong,x:jint,y:jint,id:jint,t:f32)->jint{let Some(idh)=handle(h)else{return 0};if x<0||y<0||id<0||!t.is_finite(){return 0}let Ok(mut m)=worlds().lock()else{return 0};let Some(w)=m.get_mut(&idh)else{return 0};if x as usize>=w.width||y as usize>=w.height{return 0}let i=w.idx(x as usize,y as usize);w.ids[i]=id;w.temps[i]=t;w.ages[i]=0;1}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeStep(_e:JNIEnv,_o:JObject,h:jlong)->jlong{let Some(id)=handle(h)else{return -1};let Ok(mut m)=worlds().lock()else{return -1};let Some(w)=m.get_mut(&id)else{return -1};w.step();w.tick as jlong}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeSnapshotIds(mut e:JNIEnv,_o:JObject,h:jlong)->jintArray{let Some(id)=handle(h)else{return std::ptr::null_mut()};let Ok(m)=worlds().lock()else{return std::ptr::null_mut()};let Some(w)=m.get(&id)else{return std::ptr::null_mut()};let Ok(a)=e.new_int_array(w.ids.len() as jint)else{return std::ptr::null_mut()};if e.set_int_array_region(&a,0,&w.ids).is_err(){return std::ptr::null_mut()}a.into_raw()}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeSnapshotTemperatures(mut e:JNIEnv,_o:JObject,h:jlong)->jni::sys::jfloatArray{let Some(id)=handle(h)else{return std::ptr::null_mut()};let Ok(m)=worlds().lock()else{return std::ptr::null_mut()};let Some(w)=m.get(&id)else{return std::ptr::null_mut()};let Ok(a)=e.new_float_array(w.temps.len() as jint)else{return std::ptr::null_mut()};if e.set_float_array_region(&a,0,&w.temps).is_err(){return std::ptr::null_mut()}a.into_raw()}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeSnapshotAges(mut e:JNIEnv,_o:JObject,h:jlong)->jintArray{let Some(id)=handle(h)else{return std::ptr::null_mut()};let Ok(m)=worlds().lock()else{return std::ptr::null_mut()};let Some(w)=m.get(&id)else{return std::ptr::null_mut()};let Ok(a)=e.new_int_array(w.ages.len() as jint)else{return std::ptr::null_mut()};if e.set_int_array_region(&a,0,&w.ages).is_err(){return std::ptr::null_mut()}a.into_raw()}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeSnapshotRgba(mut e:JNIEnv,_o:JObject,h:jlong)->jintArray{let Some(id)=handle(h)else{return std::ptr::null_mut()};let Ok(m)=worlds().lock()else{return std::ptr::null_mut()};let Some(w)=m.get(&id)else{return std::ptr::null_mut()};let Ok(a)=e.new_int_array(w.rgba.len() as jint)else{return std::ptr::null_mut()};if e.set_int_array_region(&a,0,&w.rgba).is_err(){return std::ptr::null_mut()}a.into_raw()}
#[no_mangle] pub extern "system" fn Java_dev_thebox_RustEngine_nativeReplaceState(mut e:JNIEnv,_o:JObject,h:jlong,ids:JIntArray<'_>,temps:JFloatArray<'_>,ages:JIntArray<'_>)->jint{let Some(id)=handle(h)else{return 0};let Ok(mut m)=worlds().lock()else{return 0};let Some(w)=m.get_mut(&id)else{return 0};let n=w.ids.len() as jint;if e.get_array_length(&ids).ok()!=Some(n)||e.get_array_length(&temps).ok()!=Some(n)||e.get_array_length(&ages).ok()!=Some(n){return 0}if e.get_int_array_region(&ids,0,&mut w.ids).is_err()||e.get_float_array_region(&temps,0,&mut w.temps).is_err()||e.get_int_array_region(&ages,0,&mut w.ages).is_err(){return 0}if w.ids.iter().any(|v|*v<0)||w.temps.iter().any(|v|!v.is_finite())||w.ages.iter().any(|v|*v<0){return 0}1}

#[cfg(test)] mod tests{
 use super::*;
 #[test]fn dimensions_are_bounded(){assert!(World::new(0,4).is_none());assert!(World::new(1000,1000).is_none());assert_eq!(World::new(20,30).unwrap().ids.len(),600)}
 #[test]fn powder_falls(){let mut w=World::new(5,5).unwrap();w.ids[2]=2;for _ in 0..30{w.step()}assert_eq!(w.ids.iter().filter(|&&id|id==2).count(),1);assert!(w.ids.iter().enumerate().any(|(i,&id)|id==2&&i/5>0))}
 #[test]fn water_evaporates_and_steam_condenses(){let mut w=World::new(3,3).unwrap();w.ids[4]=3;w.temps[4]=105.0;for _ in 0..5{w.reaction_pass()}assert_eq!(w.ids[4],4);w.temps[4]=50.0;w.reaction_pass();assert_eq!(w.ids[4],3)}
 #[test]fn renderer_produces_pixels(){let mut w=World::new(2,2).unwrap();w.ids[0]=3;w.render();assert_eq!((w.rgba[0] as u32)>>24,0xff);assert!((w.rgba[0] as u32)&0xff>0x80);assert_eq!(w.rgba[1],0xff24282f_u32 as i32)}
 #[test]fn liquid_mix_is_applied(){let mut w=World::new(2,2).unwrap();w.ids[0]=3;w.ids[1]=37;w.mixing_pass();assert_eq!(w.ids[0],37);assert_eq!(w.ids[1],37)}
}
