// Read-only check; run from a normal terminal rather than inside another sandbox.
import {spawn, spawnSync} from 'node:child_process';
import {createInterface} from 'node:readline';

if (process.platform !== 'win32') {
  console.log('Windows 샌드박스 진단은 Windows에서만 사용할 수 있습니다.');
  process.exit(0);
}
const where = spawnSync('where.exe', ['codex'], {encoding:'utf8'});
const executable = where.stdout?.split(/\r?\n/).find(path => /windowsapps.*codex\.exe$/i.test(path));
if (!executable) {
  console.error('Codex 데스크톱 실행 파일을 PATH에서 찾지 못했습니다.');
  process.exit(1);
}
const child = spawn(executable, ['app-server'], {stdio:['pipe','pipe','ignore']});
let finished = false;
const timer = setTimeout(() => finish('샌드박스 상태 확인 시간이 초과됐습니다.', 1), 20000);
function finish(message, code) {
  if (finished) return;
  finished = true; clearTimeout(timer); console.log(message); process.exitCode = code; child.kill();
}
const send = value => child.stdin.write(JSON.stringify(value) + '\n');
child.on('error', () => finish('Codex를 실행하지 못했습니다.', 1));
child.stdin.on('error', () => finish('Codex에 상태 확인 요청을 보내지 못했습니다.', 1));
child.on('exit', () => { if (!finished) finish('Codex가 상태 확인 전에 종료됐습니다.', 1); });
createInterface({input:child.stdout}).on('line', line => {
  let event; try { event = JSON.parse(line); } catch { return; }
  if (event.id === 1) {
    if (event.error) return finish('Codex 초기화에 실패했습니다.', 1);
    send({method:'initialized'});
    send({id:2,method:'windowsSandbox/readiness',params:{}});
  } else if (event.id === 2) {
    if (event.error) return finish('샌드박스 상태를 확인하지 못했습니다.', 1);
    const status = event.result?.status;
    if (status === 'ready') return finish('Windows 샌드박스 준비 상태: ready', 0);
    return finish(`Windows 샌드박스 준비 상태: ${status || 'unknown'} — Codex 설정을 확인하세요.`, 2);
  }
});
send({id:1,method:'initialize',params:{clientInfo:{name:'ai_workspace_probe',title:'AI Workspace diagnostic',version:'0.1.0'}}});
