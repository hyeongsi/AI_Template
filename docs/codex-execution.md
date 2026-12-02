# Codex 실행 연동 검증

`node scripts/probe-codex.mjs`는 로컬 Codex app-server와 임시 대화를 열어 도구를 사용하지 않는 짧은 요청을 보내고 `turn/completed` 상태를 확인한다. 실제 모델 요청이므로 계정 사용량이 발생할 수 있다. 이 진단은 기존 대화를 변경하지 않는다.

2026-11-29 확인한 범위: Windows 데스크톱에 포함된 Codex에서 초기화, 임시 대화 생성, 요청 시작 및 `completed` 이벤트 수신이 성공했다.

기존 데스크톱 대화에 요청을 보내기 전에 확인할 사항:

- 별도 app-server가 데스크톱에서 진행 중인 같은 대화를 동시에 재개할 때의 잠금 및 동기화 동작.
- 실행 중 서버 종료, 중복 전송 및 연결 끊김 이후 상태 복구.
- 명령 실행 승인 및 사용자 입력 요청을 전달하고 응답하는 절차.
- 실제 완료, 실패, 중단을 구분하고 작업 기록에 증거를 남기는 방법.

임시 대화 성공만으로 위 항목이나 기존 대화 전송이 검증된 것은 아니다.

## 데스크톱과 별도 프로세스의 쓰기 충돌

Codex 저장소에는 하나의 대화를 두 app-server가 동시에 쓰지 못하도록 제한하고, 이미 열린 대화를 별도 프로세스에서 재개할 때 충돌할 수 있다는 사례가 있다. 특히 [Windows 데스크톱에서 외부 클라이언트의 재개 충돌 사례](https://github.com/openai/codex/issues/37450)와 [쓰기 잠금 및 읽기 전용 조회 설명](https://github.com/openai/codex/issues/40558)을 참고한다. 이는 보고된 사례이며 현재 설치된 버전에서 모든 대화의 상태를 입증하지는 않는다. 잠금을 삭제하거나 데스크톱 프로세스를 종료하여 우회하지 않는다.

2026-11-29 현재 설치된 Windows 데스크톱 Codex에서 이 프로젝트의 진행 중인 대화를 대상으로 별도 app-server의 `thread/resume`을 메시지 전송 없이 시도했다. `already has an active writer` 응답으로 거부됐다. 데스크톱의 기본 제어 소켓을 통한 proxy 초기화도 연결 실패했다. 따라서 현재 열려 있는 대화의 직접 전송은 검증된 경로가 없으며, 대화 목록과 이력 조회 성공을 전송 지원으로 간주하지 않는다.

2026-12-02 일반 사용자 환경에서 현재 활성 대화에 대해 메시지를 전송하지 않고 `thread/resume`을 다시 시도했으며, 동일하게 `already has an active writer`로 거부됐다. 이 확인은 대화가 열린 당시의 결과이며 향후 버전의 지원 여부를 단정하지 않는다.

같은 날 별도의 격리된 폴더에서 `workspace-write` 모드로 파일 생성을 시험했다. Codex 도구가 `app runtime provisioning service is unavailable; refusing helper fallback` 오류를 반환했고 파일은 생성되지 않았다. Codex 샌드박스 서비스는 실행 중이며 버전이 붙은 Primary Runtime 패키지들이 설치되어 있지만, `RegisteredCore` 레지스트리 키는 발견되지 않았다. [유사한 오류에 대한 공식 저장소의 사용자 보고](https://github.com/openai/codex/issues/63716)가 있으나 이 환경에서 등록 누락이 원인이라는 증거는 아직 없다. 설정 변경이나 보안 경계 우회 없이 추가 진단이 필요하다.

공식 `windowsSandbox/readiness` 검사에서는 `updateRequired`가 반환됐다. [공식 app-server 문서](https://developers.openai.com/codex/app-server/)는 준비 상태 확인 후 설정 시작을 설명한다. 이 앱은 설정을 자동 시작하거나 운영체제 설정을 변경하지 않는다. Windows에서 상태가 `ready`가 아니면 작업 폴더 수정 실행과 해당 대화의 후속 실행을 서버에서 차단한다. 읽기 전용 모드는 이 검사로 차단하지 않는다.

2026-11-30 사용자 승인 후 공식 `windowsSandbox/setupStart`의 `elevated` 모드를 실행했다. 시작 요청은 수락됐으나 완료 이벤트는 `success: false`, `app runtime provisioning service is unavailable; refusing helper fallback`을 반환했다. 이후 준비 상태는 여전히 `updateRequired`이며 `CodexSandboxService.OpenAI.Codex` 서비스는 실행 중이었다. 이 결과만으로 서비스 연결 실패의 정확한 원인을 단정할 수 없다. 앱에서 쓰기 실행은 차단된 상태로 유지한다.

## 일반 사용자 환경 재확인

2026-12-02 중첩된 Codex 샌드박스의 영향을 구분하기 위해 일반 사용자 환경에서 데스크톱 포함 실행 파일(`codex-cli 0.171.0-alpha.13.2`)로 다시 확인했다. 공식 준비 상태는 `updateRequired`였고, 기존에 승인된 `elevated` 설정을 다시 요청했으나 같은 서비스 오류로 실패했다. 서비스는 실행 중이고 `RegisteredCore` 키는 없었지만, 이것만으로 오류 원인은 확정할 수 없다. `codex doctor --summary --ascii`도 elevated 샌드박스 구성이 미완료 또는 오래되었다고 보고했다. 설치된 데스크톱 앱은 `26.1120.6357.0`이며 진단은 더 새 버전을 알렸다. 업데이트가 이 문제를 해결하는지는 확인되지 않았다.

사용자는 일반 PowerShell에서 프로젝트 루트의 `node scripts/check-sandbox.mjs`로 공식 준비 상태를 다시 확인할 수 있다. 이 명령은 설정을 변경하거나 모델 요청을 보내지 않는다. 상태가 `ready`여도 실제 명령 실행은 별도로 검증해야 한다. 실패 시 데스크톱 업데이트 및 공식 지원 경로를 확인하며, 이 진단만을 근거로 서비스 재시작이나 레지스트리 수정을 자동 수행하지 않는다.

같은 날 공식 `codex doctor`가 권고한 관리자 설정 명령을 현재 사용자 대상으로 실행했으며, 명령은 설정 완료를 반환했다. 그러나 데스크톱 app-server의 준비 상태는 여전히 `updateRequired`였고, `windowsSandbox/setupStart` 재시도도 같은 서비스 오류로 실패했다. 따라서 관리자 명령 성공을 실제 데스크톱 런타임 복구로 간주하지 않는다.

별도로 설치된 독립 CLI `0.130.0`은 작업 폴더 프로필의 진단에서 테스트 폴더 안 파일 생성에 성공했고, 지정된 테스트 폴더 밖 쓰기는 거부했다. 이 실험은 구버전 CLI가 현재 설정의 `service_tier`를 읽지 못해 해당 진단 프로세스에서만 일시적 설정을 지정했다. 기존 설치나 사용자 설정은 바꾸지 않았다. 프로젝트의 임시 폴더에 격리 설치한 공식 CLI `0.173.0`은 같은 샌드박스 명령에서 데스크톱과 같은 서비스 오류를 반환했다. 구버전 성공만으로 최신 런타임의 안전성이나 현재 데스크톱 대화와의 호환성을 가정하지 않는다.
