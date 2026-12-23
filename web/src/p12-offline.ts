/* P12 offline cache: stable identity = asset_id@version (+ sha256 verification). */
export interface OfflineEntry {
  key:string; asset_id:string; asset_version:number; role:string; mime:string; size:number; sha256:string;
  scene_id:string; scene_version:number; word:string; title:string; savedAt:number;
}
export interface OfflineSettings {limitMb:number; wifiOnly:boolean}
export class OfflineError extends Error { constructor(public code:string,message:string){super(message)} }

const CACHE='wordflow-p12-offline-v1';
const INDEX_KEY='wordflow.p12.offline.index';
const SETTINGS_KEY='wordflow.p12.offline.settings';

export function getSettings():OfflineSettings{
  try{
    const raw=JSON.parse(localStorage.getItem(SETTINGS_KEY)||'{}');
    return {limitMb:Number(raw.limitMb)>0?Number(raw.limitMb):20,wifiOnly:!!raw.wifiOnly};
  }catch{return {limitMb:20,wifiOnly:false}}
}
export function saveSettings(s:OfflineSettings){localStorage.setItem(SETTINGS_KEY,JSON.stringify(s))}

export function loadIndex():Record<string,OfflineEntry>{
  try{return JSON.parse(localStorage.getItem(INDEX_KEY)||'{}')||{}}catch{return {}}
}
function saveIndex(index:Record<string,OfflineEntry>){localStorage.setItem(INDEX_KEY,JSON.stringify(index))}
export function totalBytes(){return Object.values(loadIndex()).reduce((a,b)=>a+Number(b.size||0),0)}

async function openCache(){
  if(!('caches' in window))throw new OfflineError('cache_unsupported','当前浏览器不支持离线缓存。');
  return caches.open(CACHE);
}
function cacheRequest(key:string){return new Request('/__p12_offline__/'+encodeURIComponent(key))}

export async function sha256Hex(blob:Blob):Promise<string>{
  const buf=await blob.arrayBuffer();
  if(!crypto?.subtle)throw new OfflineError('crypto_unsupported','浏览器不支持 SHA-256 校验。');
  const digest=await crypto.subtle.digest('SHA-256',buf);
  return Array.from(new Uint8Array(digest)).map(b=>b.toString(16).padStart(2,'0')).join('');
}

export function wifiState(){
  const conn:any=(navigator as any).connection;
  const type=String(conn?.type||'');
  if(!conn||!type)return {supported:false,type:'unknown',allowed:true,note:'浏览器不提供网络类型信息，Wi-Fi 限制无法强制生效（仅记录选项）。'};
  return {supported:true,type,allowed:type==='wifi'||type==='ethernet',note:`当前网络类型：${type}`};
}

export async function readOffline(key:string, expectedSha?:string):Promise<Blob|null>{
  try{
    const cache=await openCache();
    const r=await cache.match(cacheRequest(key));
    if(!r)return null;
    const blob=await r.blob();
    if(expectedSha){const got=await sha256Hex(blob);if(got!==expectedSha){
      // A mismatched cached blob is never used. Keep it isolated under its own key; caller falls back to network.
      return null;
    }}
    return blob;
  }catch{return null}
}

export async function putOffline(item:{offline_key:string;asset_id:string;asset_version:number;role:string;mime:string;size:number;sha256:string},
  blob:Blob, sceneId:string, sceneVersion:number, word:string, title:string){
  const settings=getSettings();
  const index=loadIndex();
  const prev=index[item.offline_key];
  const used=totalBytes()-(prev?Number(prev.size||0):0);
  if(used+Number(item.size||blob.size)>settings.limitMb*1024*1024){
    throw new OfflineError('space_insufficient',`离线容量不足：上限 ${settings.limitMb} MB，已用 ${(used/1048576).toFixed(2)} MB，本资源需要 ${(Number(item.size||blob.size)/1048576).toFixed(2)} MB。请清理旧资源或提高上限。`);
  }
  const cache=await openCache();
  try{
    await cache.put(cacheRequest(item.offline_key),new Response(blob,{headers:{'Content-Type':item.mime,'X-P12-Offline-Key':item.offline_key,'X-P12-Sha256':item.sha256}}));
  }catch(e:any){
    throw new OfflineError('space_insufficient','浏览器离线存储配额不足，无法保存该资源。');
  }
  index[item.offline_key]={key:item.offline_key,asset_id:item.asset_id,asset_version:item.asset_version,role:item.role,mime:item.mime,
    size:Number(item.size||blob.size),sha256:item.sha256,scene_id:sceneId,scene_version:sceneVersion,word,title,savedAt:Date.now()};
  saveIndex(index);
  return index[item.offline_key];
}

export async function removeOffline(key:string){
  try{const cache=await openCache();await cache.delete(cacheRequest(key))}catch{/* ignore */}
  const index=loadIndex();delete index[key];saveIndex(index);
}
export async function clearOffline(){
  try{const cache=await openCache();
    for(const key of Object.keys(loadIndex()))await cache.delete(cacheRequest(key));
  }catch{/* ignore */}
  saveIndex({});
}

export async function fetchAndVerify(item:{url:string;offline_key:string;sha256:string}, signal:AbortSignal|undefined,
  getBlob:(p:string)=>Promise<{blob:Blob}>):Promise<Blob>{
  if(signal?.aborted)throw new OfflineError('cancelled','下载已取消。');
  let blob:Blob;
  try{blob=(await getBlob(item.url)).blob}
  catch(e:any){if(signal?.aborted)throw new OfflineError('cancelled','下载已取消。');throw new OfflineError('network_error',e?.message||'网络错误，下载失败。')}
  if(signal?.aborted)throw new OfflineError('cancelled','下载已取消。');
  const got=await sha256Hex(blob);
  if(got!==item.sha256)throw new OfflineError('checksum_mismatch','文件校验失败：SHA-256 与清单不一致，已丢弃。');
  return blob;
}