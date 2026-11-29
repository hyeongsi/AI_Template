// Read-only diagnostic: the thread is ephemeral and the prompt requests no tools.
import { spawn, spawnSync } from 'node:child_process';

let executable = 'codex';
if (process.platform === 'win32') {
  const result = spawnSync('where.exe', ['codex'], {encoding:'utf8'});
  executable = result.stdout?.split(/\r?\n/).find(path => /windowsapps.*codex\.exe$/i.test(path));
  if (!executable) throw new Error('Codex 데스크톱 실행 파일을 PATH에서 찾지 못했습니다.');
}
const processHandle = spawn(executable, ['app-server'], {stdio:['pipe','pipe','pipe']});
const send = value => processHandle.stdin.write(JSON.stringify(value) + '\n');
let buffer = '', threadId, finished = false;
const timeout = setTimeout(() => finish('시간 초과', false), 60000);
function finish(message, success) {
  if (finished) return;
  finished = true; clearTimeout(timeout);
  console.log(message); process.exitCode = success ? 0 : 1; processHandle.kill();
}
processHandle.on('error', () => finish('Codex를 실행하지 못했습니다.', false));
processHandle.on('exit', () => { if (!finished) finish('Codex가 완료 전에 종료됐습니다.', false); });
processHandle.stdout.on('data', chunk => {
  buffer += chunk.toString();
  let newline;
  while ((newline = buffer.indexOf('\n')) >= 0) {
    const line = buffer.slice(0, newline); buffer = buffer.slice(newline + 1);
    let event; try { event = JSON.parse(line); } catch { continue; }
    if (event.id && event.error) return finish(`Codex 요청 실패: ${event.error.message}`, false);
    if (event.id === 1) {
      send({method:'initialized'});
      send({id:2,method:'thread/start',params:{ephemeral:true,approvalPolicy:'never',sandbox:'read-only'}});
    } else if (event.id === 2) {
      threadId = event.result.thread.id;
      send({id:3,method:'turn/start',params:{threadId,input:[{type:'text',text:'Reply with the single word OK. Do not use tools.'}]}});
    } else if (event.method === 'turn/completed' && event.params?.threadId === threadId) {
      return finish(`임시 대화 결과: ${event.params.turn.status}`, event.params.turn.status === 'completed');
    } else if (event.id && event.method) {
      send({id:event.id,error:{code:-32000,message:'Requests are not supported by this diagnostic'}});
    }
  }
});
send({id:1,method:'initialize',params:{clientInfo:{name:'ai_workspace_probe',title:'AI Workspace diagnostic',version:'0.1.0'}}});
