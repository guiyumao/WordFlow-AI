export function norm(x){return String(x??'').trim().toLowerCase().replace(/’/g,"'").replace(/\s+/g,' ')}
export function matching(rows,q){
  const k=norm(q);return !k?rows:rows.filter(({content:c})=>[c.target,c.phrase,c.meaning,c.scene].some(v=>norm(v).includes(k))).sort((a,b)=>Number(norm(b.content.target)===k||norm(b.content.phrase)===k)-Number(norm(a.content.target)===k||norm(a.content.phrase)===k))
}
export function creditPhoto(photos,c,stage){
  return photos.find(p=>p.phrase===c.phrase && p.stage===stage && p.sentence===c[stage]);
}
export function hiddenLine(c,stage){const a=answerFor(c,stage);return c[stage].replace(new RegExp('(?<![a-z])'+a.replace(/[.*+?^${}()|[\]\\]/g,'\\$&')+'(?![a-z])','gi'),'________')}
export function answerFor(c,stage){return stage==='first'?c.target:c.phrase}
export function linkURL(s){try {const u=new URL(s);return u.protocol==='https:'?u.href:undefined}catch{return undefined}}
export function checkAnswer(input,c,stage){return norm(input)===norm(answerFor(c,stage))}
