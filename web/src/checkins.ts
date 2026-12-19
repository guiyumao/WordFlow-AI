import {api} from './api';
export interface CheckinSummary {today:string;checked_today:boolean;days:{date:string;checked:boolean}[]}
function zoneQuery(){
 return '?'+new URLSearchParams({tz:Intl.DateTimeFormat().resolvedOptions().timeZone||'UTC'}).toString();
}
export function fetchCheckins(){return api<CheckinSummary>('/checkins'+zoneQuery());}
export function saveCheckin(){return api<CheckinSummary>('/checkins/today'+zoneQuery(),'POST');}
