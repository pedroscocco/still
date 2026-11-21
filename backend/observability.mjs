import { mkdirSync, readFileSync, writeFileSync, renameSync, existsSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { randomUUID } from 'node:crypto';
const ID = /^[a-zA-Z0-9_-]{1,80}$/;
const kinds = ['screen','action','network','error','crash','process_exit','server_request','runner'];
const statuses = ['new','in_progress','done','wont_fix'];
function str(v, max, fallback = '') { return typeof v === 'string' ? v.slice(0,max) : fallback; }
function id(v) { if (typeof v !== 'string' || !ID.test(v)) throw Error('Invalid ID.'); return v; }
function at(v) { if (!Number.isFinite(v) || v < 0 || v > Date.now()+86400000) throw Error('Invalid timestamp.'); return v; }
export class Store {
  constructor(dir) { this.dir=resolve(dir); mkdirSync(join(dir,'reports'),{recursive:true,mode:0o700}); this.events=this.read(join(dir,'events.json'),[]); }
  read(path, fallback) { try { return JSON.parse(readFileSync(path,'utf8')); } catch(e) { if(e.code==='ENOENT')return fallback; throw e; } }
  write(path, value) { const tmp=path+'.tmp'; writeFileSync(tmp,JSON.stringify(value),{mode:0o600}); renameSync(tmp,path); }
  normalize(e) {
    if (!e || !kinds.includes(e.kind)) throw Error('Invalid diagnostic kind.');
    const result={id:id(e.id),at:at(e.at),kind:e.kind,level:['info','warning','error','fatal'].includes(e.level)?e.level:'info',
      device:id(e.device),session:id(e.session),build:str(e.build,40),screen:str(e.screen,40),name:str(e.name,100),
      requestId:str(e.requestId,80),durationMs:Math.max(0,Math.min(Number(e.durationMs)||0,3600000)),status:Math.max(0,Math.min(Number(e.status)||0,999)),
      detail:str(e.detail,500),stack:str(e.stack,8000),receivedAt:Date.now()};
    // Only explicit diagnostic fields survive; never accept arbitrary request payloads/headers.
    return result;
  }
  ingest(batch) {
    if (!Array.isArray(batch) || batch.length<1 || batch.length>50) throw Error('Send 1–50 diagnostic events.');
    const entries=batch.map(e=>this.normalize(e)); const known=new Set(this.events.map(e=>e.id));
    for(const event of entries) if(!known.has(event.id)) { this.events.push(event);known.add(event.id); }
    this.events=this.events.filter(e=>e.receivedAt>Date.now()-14*86400000).slice(-5000);
    this.write(join(this.dir,'events.json'),this.events);
    for(const e of entries) if(e.kind==='crash'||e.level==='fatal'||(e.kind==='runner'&&e.level==='error')) {
      try { this.report({id:e.id,at:e.at,kind:e.kind==='crash'?'crash':'incident',note:e.name||e.kind,device:e.device,session:e.session,build:e.build,screen:e.screen,events:[e]}); } catch { /* The diagnostic remains available if the report queue is full. */ }
    }
    return {accepted:entries.map(e=>e.id)};
  }
  record(kind, level, name, extra={}) { return this.ingest([{id:randomUUID(),at:Date.now(),device:'companion',session:'companion',build:'0.3.0',kind,level,name,...extra}]); }
  diagnostics({device,session,after=0,limit=200}={}) {
    return this.events.filter(e=>(!device||e.device===device)&&(!session||e.session===session)&&e.at>=after).slice(-Math.min(500,Math.max(1,Number(limit)||200)));
  }
  image(value) {
    if(value==null)return undefined;
    if(typeof value!=='string'||value.length>2800000||! /^[A-Za-z0-9+/]*={0,2}$/.test(value))throw Error('Invalid screenshot.');
    const bytes=Buffer.from(value,'base64');
    if(bytes.length>2000000||bytes.length<4||bytes[0]!==255||bytes[1]!==216||bytes[2]!==255)throw Error('Screenshot must be a JPEG under 2 MB.');
    return bytes;
  }
  report(input) {
    const reportId=id(input.id); const folder=join(this.dir,'reports',reportId), path=join(folder,'report.json');
    if(existsSync(path))return {id:reportId,status:this.read(path).status,duplicate:true};
    // From 0.9.8 the phone sends kind 'report' (the note says what it is); a missing kind means the same. Older builds'
    // bug/request/design/other still validate, so their queued reports arrive and stored ones keep their kind.
    const kind=input.kind??'report';
    if(!['report','bug','request','design','other','crash','incident'].includes(kind))throw Error('Invalid report type.');
    if(typeof input.note!=='string'||!input.note.trim()||input.note.length>4000)throw Error('Add a note under 4000 characters.');
    if(!Array.isArray(input.events)||input.events.length>50)throw Error('Invalid activity trail.');
    const events=input.events.map(e=>this.normalize(e));
    const record={id:reportId,at:at(input.at),receivedAt:Date.now(),kind,note:input.note,device:id(input.device),session:id(input.session),build:str(input.build,40),screen:str(input.screen,40),log:str(input.log,100000),events,status:'new',resolution:'',images:[]};
    const images={screen:this.image(input.screenshot),marked:this.image(input.annotated)};
    if(this.list().length>=300)throw Error('Report queue full. Archive old reports on the Mac.');
    mkdirSync(folder,{recursive:true,mode:0o700});
    for(const [name,bytes] of Object.entries(images)) if(bytes) { writeFileSync(join(folder,name+'.jpg'),bytes,{mode:0o600});record.images.push(name); }
    this.write(path,record); return {id:reportId,status:'new',duplicate:false};
  }
  list(status) {
    return readdirSync(join(this.dir,'reports')).filter(n=>ID.test(n)).map(n=>this.read(join(this.dir,'reports',n,'report.json'),null)).filter(Boolean)
      .filter(r=>!status||r.status===status).sort((a,b)=>b.receivedAt-a.receivedAt).map(({events,log,...r})=>({...r,eventCount:events.length}));
  }
  get(reportId) {
    const report=this.read(join(this.dir,'reports',id(reportId),'report.json'),null);if(!report)return null;
    const requestIds=new Set(report.events.map(e=>e.requestId).filter(Boolean));
    const nearby=this.events.filter(e=>e.at>=report.at-300000&&e.at<=report.at+60000&&
      ((e.device===report.device&&e.session===report.session)||(e.requestId&&requestIds.has(e.requestId))));
    return {...report,relatedEvents:nearby,folder:join(this.dir,'reports',reportId)};
  }
  update(reportId, status, resolution='') {
    if(!statuses.includes(status)||typeof resolution!=='string'||resolution.length>4000)throw Error('Invalid report update.');
    const path=join(this.dir,'reports',id(reportId),'report.json'); const report=this.read(path,null);if(!report)return null;
    report.status=status;report.resolution=resolution;report.updatedAt=Date.now();this.write(path,report);return report;
  }
  summary() {
    const recent=this.events.filter(e=>e.at>Date.now()-86400000);
    return {events24h:recent.length,errors24h:recent.filter(e=>['error','fatal'].includes(e.level)).length,
      openReports:this.list().filter(r=>['new','in_progress'].includes(r.status)).length,
      recentErrors:recent.filter(e=>['error','fatal'].includes(e.level)).slice(-20)};
  }
}
