#!/usr/bin/env node
// Run from the deployed checkout. Results contain intentionally submitted private reports, request text and voice sample references.
import { readFile } from 'node:fs/promises';
const args=[], flags={}; // --json is a switch; --since and --window take a value.
for(const rest=process.argv.slice(2);rest.length;) { const a=rest.shift(); if(a==='--json')flags.json=true; else if(a.startsWith('--'))flags[a.slice(2)]=rest.shift(); else args.push(a); }
const [command='summary',id,status,...note]=args;
/** "7d", "12h", "30m", "90s" → milliseconds. */
function duration(v, fallback) { const m=String(v??'').match(/^(\d+)([dhms])$/); if(v==null)return fallback; if(!m)throw Error('Use a duration like 7d, 12h or 30m.'); return Number(m[1])*{d:86400000,h:3600000,m:60000,s:1000}[m[2]]; }
const token=(await readFile('.local/token','utf8')).trim();
let path='/v1/diagnostics/summary', method='GET', body, show=null;
if(command==='reports')path='/v1/reports'+(id?'?status='+encodeURIComponent(id):'');
else if(command==='events')path='/v1/diagnostics'+(id?'?device='+encodeURIComponent(id):'');
else if(command==='report')path='/v1/reports/'+encodeURIComponent(id);
else if(command==='update') { path='/v1/reports/'+encodeURIComponent(id);method='PATCH';body=JSON.stringify({status,resolution:note.join(' ')}); }
else if(command==='requests') {
  const since=Date.now()-duration(flags.since,7*86400000);
  if(id==='repeats') { path='/v1/requests/repeats?since='+since+(flags.window?'&window='+duration(flags.window):''); show=showRepeats; }
  else if(!id) { path='/v1/requests?since='+since; show=showRequests; }
  else throw Error('Use requests [--since 7d] [--json] | requests repeats [--since 7d] [--window 5m] [--json]');
}
else if(command==='samples') { path='/v1/voice-samples'; show=showSamples; }
else if(command!=='summary')throw Error('Use summary | reports [status] | events [device] | report ID | update ID STATUS [resolution] | requests [repeats] [--since 7d] [--window 5m] [--json] | samples [--json]');
const res=await fetch((process.env.STILL_COMPANION||'http://127.0.0.1:9137')+path,{method,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body});
if(!res.ok)throw Error('Companion returned '+res.status);
const result=await res.json();
if(show&&!flags.json)show(result);else console.log(JSON.stringify(result,null,2));

function time(at) { const d=new Date(at),p=n=>String(n).padStart(2,'0'); return `${d.getFullYear()}-${p(d.getMonth()+1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`; }
function line(r, indent='') {
  const outcome=[r.outcome, r.action, r.blocked?'(block screen)':'', r.error?'“'+r.error+'”':'', r.answerChars?r.answerChars+' chars':''].filter(Boolean).join(' ');
  const timing=[r.ms?r.ms+' ms':'', r.tailError?'stream cut after the action: '+r.tailError:''].filter(Boolean).join(', ');
  console.log(`${indent}${time(r.at)}  ${r.mode.padEnd(17)} ${JSON.stringify(r.text)}`);
  if(r.transcript&&r.transcript!==r.text)console.log(`${indent}${' '.repeat(21)}heard: ${JSON.stringify(r.transcript)}`);
  if(r.retryOf)console.log(`${indent}${' '.repeat(21)}retry of: ${r.retryOf}`);
  console.log(`${indent}${' '.repeat(21)}→ ${outcome}${timing?'  ('+timing+')':''}  [${r.build}]`);
  if(r.answer)console.log(`${indent}${' '.repeat(21)}answer: ${JSON.stringify(r.answer.length>160?r.answer.slice(0,160)+'…':r.answer)}`);
}
function showRequests({requests}) {
  if(!requests.length)return console.log('No assistant requests in that period.');
  for(const r of requests)line(r);
  console.log(`\n${requests.length} request${requests.length===1?'':'s'}.`);
}
function showRepeats({groups}) {
  if(!groups.length)return console.log('No repeated tries in that period.');
  for(const g of groups) {
    console.log(`\n${g.tries} tries in ${Math.round((g.to-g.from)/1000)} s, ${g.failedTries} failed; ended: ${g.ended}`);
    for(const r of g.requests)line(r,'  ');
  }
  console.log(`\n${groups.length} group${groups.length===1?'':'s'}. For each: what could Still have done better the first time?`);
}
function showSamples({count,samples}) {
  if(!count)return console.log('No voice samples yet. Record them in Settings › Dictation › Record voice samples.');
  const tags={};
  for(const s of samples) {
    const tag=s.voice+'/'+s.place; tags[tag]=(tags[tag]||0)+1;
    const ref=s.reference.length>90?s.reference.slice(0,90)+'…':s.reference;
    console.log(`${time(s.at)}  ${s.id.slice(0,8)}  ${(s.durationMs/1000).toFixed(1).padStart(5)} s  ${tag.padEnd(14)} ${s.origin?`(${s.origin.surface}, ${s.origin.tier}) `:''}${s.fromDraft?'(from draft) ':''}${JSON.stringify(ref)}  [${s.build}]`);
  }
  console.log(`\n${count} sample${count===1?'':'s'} in .local/voice-samples: `+Object.entries(tags).map(([t,n])=>n+' '+t).join(', ')+'. Score them with node scripts/voice-bench.mjs.');
}
