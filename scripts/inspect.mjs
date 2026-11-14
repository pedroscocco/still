#!/usr/bin/env node
// Run from the deployed checkout. Results contain intentionally submitted private reports.
import { readFile } from 'node:fs/promises';
const [command='summary',id,status,...note]=process.argv.slice(2);
const token=(await readFile('.local/token','utf8')).trim();
let path='/v1/diagnostics/summary', method='GET', body;
if(command==='reports')path='/v1/reports'+(id?'?status='+encodeURIComponent(id):'');
else if(command==='events')path='/v1/diagnostics'+(id?'?device='+encodeURIComponent(id):'');
else if(command==='report')path='/v1/reports/'+encodeURIComponent(id);
else if(command==='update') { path='/v1/reports/'+encodeURIComponent(id);method='PATCH';body=JSON.stringify({status,resolution:note.join(' ')}); }
else if(command!=='summary')throw Error('Use summary | reports [status] | events [device] | report ID | update ID STATUS [resolution]');
const res=await fetch('http://127.0.0.1:9137'+path,{method,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body});
if(!res.ok)throw Error('Companion returned '+res.status);
console.log(JSON.stringify(await res.json(),null,2));
