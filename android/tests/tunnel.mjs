import { createRelay } from '../../tools/web-relay/relay.js';
import { mkdtempSync,readFileSync,rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { execFileSync,spawn } from 'node:child_process';
import { once } from 'node:events';
import { X509Certificate } from 'node:crypto';
const dir=mkdtempSync(tmpdir()+'/android-tunnel-');
try {
  execFileSync('openssl',['req','-x509','-nodes','-newkey','ec','-pkeyopt','ec_paramgen_curve:P-256','-subj','/CN=localhost','-keyout','key','-out','cert'],{cwd:dir,stdio:'ignore'});
  const cert=readFileSync(dir+'/cert');
  const auth={session:()=>({user:'alice',id:'test'}),track(){}};
  const {gateway,minecraft}=createRelay({cert,key:readFileSync(dir+'/key'),auth,origin:'https://test.example.org',domain:'play.example.org',port:25569,bedrock:{ip:"127.0.0.1",first:19195,last:19195}});
  try {
    for(const s of [gateway,minecraft]) {
      s.listen(s===minecraft ? 25569 : 0,'127.0.0.1');
      await once(s,'listening');
    }
    const url='ws://127.0.0.1:'+gateway.address().port+'/relay/ws?user=alice';
    const child=spawn('java',['-cp',process.argv[2],'online.j2mc.acloud.TunnelTest',url,new X509Certificate(cert).fingerprint256.replaceAll(':','').toLowerCase(),dir+'/key-android'],{stdio:'inherit',timeout:30000});
    if ((await once(child,'exit'))[0]!==0) throw Error('Tunnel test failed');
  } finally { gateway.close(); minecraft.close(); }
} finally { rmSync(dir,{recursive:true,force:true}); }
