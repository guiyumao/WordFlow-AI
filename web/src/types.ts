export type Role='student'|'content_editor'|'reviewer'|'admin';
export interface User {id:string;username:string;nickname?:string;role:Role}
export interface Content {
  target:string;phrase:string;meaning:string;scene:string;first:string;firstZh:string;second:string;secondZh:string;tip:string;
  source?:string;textCredits?:{side:string;language:string;author:string;sentenceId:number;edited:boolean}[];
  altCredits?:{side:string;article:string;corpusId:string;englishEdited:boolean;mandarinEdited:boolean}[];
}
export type Stage='first'|'second';
export interface Photo {phrase:string;stage:Stage;sentence:string;file:string;caption:string;author:string;title:string;source:string;license:string;licenseUrl:string;changes:string}
export interface Scene {id:string|number;version:number;content:Content}
export interface Baseline {version:string;headwords:number;exercises:number;photos:number;items:Scene[]}
export const fields:Record<keyof Pick<Content,'target'|'phrase'|'meaning'|'scene'|'first'|'firstZh'|'second'|'secondZh'|'tip'>,string>={target:'词头',phrase:'固定搭配',meaning:'中文释义',scene:'场景标题',first:'例句一（英）',firstZh:'例句一（中）',second:'例句二（英）',secondZh:'例句二（中）',tip:'学习提示'};
export type State='draft'|'submitted'|'approved'|'rejected'|'published';
export interface AdminScene {id:number;status:State;revision:number;published_version:number|null;content:Content;reason:string;author_id:string;submitter_id?:string|null}
export const states:Record<State,string>={draft:'草稿',submitted:'待审核',approved:'审核通过',rejected:'已退回',published:'已发布'};
export const roles:Record<Role,string>={student:'学习者',content_editor:'内容编辑',reviewer:'审核发布员',admin:'系统管理员'};
