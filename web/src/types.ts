export type Role='student'|'content_editor'|'reviewer'|'admin';
export interface User {id:string;username:string;nickname?:string;role:Role}
export interface Content {
  target:string;phrase:string;meaning:string;scene:string;first:string;firstZh:string;second:string;secondZh:string;tip:string;
  source?:string;textCredits?:{side:string;language:string;author:string;sentenceId:number;edited:boolean}[];
  altCredits?:{side:string;article:string;corpusId:string;englishEdited?:boolean;mandarinEdited?:boolean}[];
}
export const fields:Record<keyof Pick<Content,'target'|'phrase'|'meaning'|'scene'|'first'|'firstZh'|'second'|'secondZh'|'tip'>,string>={target:'词头',phrase:'固定搭配',meaning:'中文释义',scene:'场景标题',first:'例句一（英）',firstZh:'例句一（中）',second:'例句二（英）',secondZh:'例句二（中）',tip:'学习提示'};
export type State='draft'|'submitted'|'approved'|'rejected'|'published'|'offline';
export interface AdminScene {id:number;status:State;revision:number;published_version:number|null;content:Content;reason:string;author_id:string;submitter_id?:string|null}
export const states:Record<State,string>={draft:'草稿',submitted:'待审核',approved:'审核通过',rejected:'已退回',published:'已发布',offline:'已下架'};
export const roles:Record<Role,string>={student:'学习者',content_editor:'内容编辑',reviewer:'审核发布员',admin:'系统管理员'};

/** GET /api/v1/scenes item: one immutable release that is live for learners. */
export interface PublishedScene {id:number;version:number;published_at?:number;content:Content}
/** GET/POST /api/v1/scene-practice */
export interface PracticeEvent {
  id:string;scene_key:string;target:string;phrase:string;
  first_independent:boolean;second_independent:boolean;completed_at:number;platform?:string;
}
export interface CheckinSummary {today:string;checked_today:boolean;days:{date:string;checked:boolean}[]}
export interface Dashboard {
  vocab:{tracked:number;mastered:number;total_reviews:number;retention_rate:number};
  exam:{attempts:number;unresolved_wrong:number};
  ai:{stories:number;dialogues:number};
  weak_points:string[];
}
export interface SyncStatus {cursor:number;counts:Record<string,number>;last_change_at:number;server_time:number}
export interface SyncChange {seq:number;entity_type:string;entity_id:string;operation:string;version:number;payload:Record<string,unknown>;created_at:number}