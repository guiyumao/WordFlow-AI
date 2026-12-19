import {ref,shallowRef} from 'vue';
import type {User} from './types';
export const identity=shallowRef<User|null>(null), expired=ref(false);
let access='', refresh='', epoch=0, refreshing:Promise<void>|null=null;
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
}
export function clear(expire=false){epoch++;access='';refresh='';refreshing=null;identity.value=null;expired.value=expire}
export async function authenticate(mode:'login'|'register',username:string,password:string){
  clear();const v=epoch;const a=await request<Auth>('/auth/'+mode,'POST',{username,password,device:device()},'');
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
