import {ref,shallowRef} from 'vue';
import type {User} from './types';
export const identity=shallowRef<User|null>(null), expired=ref(false);
let access='', refresh='', epoch=0, refreshing:Promise<void>|null=null;
const SESSION='wordflow.web.session';
interface Auth {access_token:string;refresh_token:string;user:User}
export class ApiError extends Error { constructor(public status:number,message:string){super(message)} }
function device(){
  const key='wordflow.web.device'; let id=sessionStorage.getItem(key);
  if(!id){id=crypto.randomUUID();sessionStorage.setItem(key,id)}
  return {device_id:id,device_name:'WordFlow Web',platform:'web',app_version:'0.1.0'};
}
async function request<T>(path:string,method:string,body:unknown,token:string):Promise<T>{
  const r=await fetch('/api/v1'+path,{method,cache:'no-store',headers:{Accept:'application/json',...(body===undefined?{}:{'Content-Type':'application/json'}),...(token?{Authorization:'Bearer '+token}:{})},
    body:body===undefined?undefined:JSON.stringify(body),credentials:'omit',signal:AbortSignal.timeout(18000)});
  let e;try{e=await r.json()}catch{throw new ApiError(r.status,'接口没有返回 JSON，请检查后端连接。')}
  if(!r.ok||e.code!==0)throw new ApiError(r.status,typeof e.message==='string'?e.message:typeof e.detail==='string'?e.detail:Array.isArray(e.detail)?e.detail.map((x:{msg?:string})=>x.msg).filter(Boolean).join('；'):'请求失败，请稍后重试。');
  return e.data as T;
}
function store(a:Auth){
  if(!a.user||!a.user.id||!['student','content_editor','reviewer','admin'].includes(a.user.role))throw new ApiError(403,'账号角色不可识别。请检查后端版本。');
  access=a.access_token;refresh=a.refresh_token;identity.value=a.user;expired.value=false;
  // Survive a hard reload: the token pair lives in sessionStorage, not memory only.
  sessionStorage.setItem(SESSION,JSON.stringify({access_token:access,refresh_token:refresh,user:a.user}));
}
/** Rebuild the in-memory session after a reload; the caller re-validates it. */
export function restore():boolean{
  let saved:Auth|null=null;
  try{saved=JSON.parse(sessionStorage.getItem(SESSION)||'null')}catch{saved=null}
  if(!saved||!saved.access_token||!saved.user||!['student','content_editor','reviewer','admin'].includes(saved.user.role)){
    sessionStorage.removeItem(SESSION);return false;
  }
  access=saved.access_token;refresh=saved.refresh_token||'';identity.value=saved.user;expired.value=false;
  return true;
}
export function clear(expire=false){epoch++;access='';refresh='';refreshing=null;identity.value=null;expired.value=expire;sessionStorage.removeItem(SESSION)}
export async function signin(username:string,password:string){
  clear();const v=epoch;const a=await request<Auth>('/auth/login','POST',{username,password,device:device()},'');
  if(v!==epoch)throw new ApiError(409,'账号已切换');store(a);
}
export async function api<T>(path:string,method='GET',body?:unknown):Promise<T>{
  const v=epoch;if(!access)throw new ApiError(401,'请先登录');
  const current=()=>{if(v!==epoch)throw new ApiError(401,'会话已切换')};
  try{const data=await request<T>(path,method,body,access);current();return data}
  catch(e){current();if(!(e instanceof ApiError)||e.status!==401)throw e}
  if(!refreshing){
    refreshing=request<Auth>('/auth/refresh','POST',{refresh_token:refresh,device:device()},'').then(r=>{current();store(r)}).catch(e=>{if(epoch===v)clear(true);throw e}).finally(()=>{if(epoch===v)refreshing=null});
  }
  await refreshing;current();
  const data=await request<T>(path,method,body,access);current();return data;
}
export async function checkMe(){const r=await api<{user:User}>('/auth/me');identity.value=r.user;}
export async function signout(){
  const a=access,r=refresh;clear();
  if(a)await request('/auth/logout','POST',{refresh_token:r},a);
}
export function why(e:unknown){return e instanceof Error?e.message:'暂时无法完成请求。'}

/* ---------- P12 binary/upload helpers ---------- */
async function rawRequest(path:string,method:string,body:BodyInit|undefined):Promise<Response>{
  const v=epoch;
  const go=async(token:string)=>fetch('/api/v1'+(path.startsWith('/api/v1/')?path.slice(7):path),{method,cache:'no-store',headers:{Accept:'application/json, */*',...(token?{Authorization:'Bearer '+token}:{})},
    body,credentials:'omit',signal:AbortSignal.timeout(30000)});
  if(!access)throw new ApiError(401,'请先登录');
  let r=await go(access);
  if(r.status===401&&refresh){
    if(!refreshing){
      refreshing=request<Auth>('/auth/refresh','POST',{refresh_token:refresh,device:device()},'').then(res=>{if(epoch===v)store(res)}).finally(()=>{if(epoch===v)refreshing=null});
    }
    try{await refreshing}catch(e){if(epoch===v)clear(true);throw e}
    if(epoch!==v)throw new ApiError(401,'会话已切换');
    r=await go(access);
  }
  return r;
}
async function errorOf(r:Response):Promise<ApiError>{
  const text=await r.text();let msg='请求失败，请稍后重试。';
  try{const e=JSON.parse(text);msg=typeof e.message==='string'?e.message:typeof e.detail==='string'?e.detail:msg}catch{msg=text.slice(0,160)||msg}
  return new ApiError(r.status,msg);
}
export async function apiBlob(path:string):Promise<{blob:Blob;headers:Headers}>{
  const r=await rawRequest(path,'GET',undefined);
  if(!r.ok)throw await errorOf(r);
  return {blob:await r.blob(),headers:r.headers};
}
export async function apiForm<T>(path:string,method:string,form:FormData):Promise<T>{
  const r=await rawRequest(path,method,form);
  if(!r.ok)throw await errorOf(r);
  const e=await r.json();
  if(e.code!==0)throw new ApiError(r.status,typeof e.message==='string'?e.message:'请求失败');
  return e.data as T;
}
export async function apiSend<T>(path:string,method:string,body:unknown):Promise<T>{
  return api<T>(path,method,body);
}
