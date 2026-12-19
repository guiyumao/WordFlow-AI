export interface PracticeDraft {
  id:string;
  scene_key:string;
  target:string;
  phrase:string;
  first_independent:boolean;
  second_independent:boolean;
  completed_at:number;
}
export interface PracticeEvent extends PracticeDraft {platform:'web'|'android'|'other'}
export interface PracticePage {items:PracticeEvent[];total:number}

const normalize=(s:string)=>s.trim().toLowerCase().replace(/’/g,"'").replace(/\s+/g,' ').replace(/[.!?。！？]+$/u,'').trim();
export function practiceKey(target:string,phrase:string){
  return Array.from(normalize(target)+'|'+normalize(phrase)).slice(0,128).join('');
}
function prefix(user:string){return 'wordflow.scene-outbox.v1:'+encodeURIComponent(user)+':'}
export function putPending(user:string,draft:PracticeDraft){
  localStorage.setItem(prefix(user)+draft.id,JSON.stringify(draft));
}
export function clearPending(user:string,id:string){localStorage.removeItem(prefix(user)+id)}
export function listPending(user:string):PracticeDraft[]{
  const p=prefix(user), ids=Object.keys(localStorage).filter(key=>key.startsWith(p));
  return ids.flatMap(key=>{
    try {
      const item=JSON.parse(localStorage.getItem(key)??'null') as PracticeDraft|null;
      return item&&key===p+item.id&&typeof item.completed_at==='number'?[item]:[];
    } catch { return [] }
  }).sort((a,b)=>a.completed_at-b.completed_at||a.id.localeCompare(b.id));
}
