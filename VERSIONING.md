# 버전 체계

jDwgParser의 버전은 [Semantic Versioning 2.0.0](https://semver.org/lang/ko/)을 따르는 `주.부.수`(`MAJOR.MINOR.PATCH`) 세 숫자입니다. 첫 버전은 **0.1.0**입니다.

## 버전을 어디서 보나

| 어디서 | 방법 |
|---|---|
| 명령 | `java -jar jdwgparser-0.2.0.jar --version` → `jDwgParser 0.2.0 (built 2026-11-26 08:18 UTC; Java 21.0.10; Windows 11 10.0 aarch64)` |
| 변환 실패 | 실패가 있으면 마지막에 같은 줄을 "버그 보고에 붙일 줄"로 출력합니다 |
| Java API | `io.dwg.api.Version.number()`, `built()`, `describe()` |
| jar | 파일 이름 `jdwgparser-0.2.0.jar`, `META-INF/MANIFEST.MF`의 `Implementation-Version` |

버전의 원본은 `pom.xml`의 `<version>` 하나입니다. 빌드가 이 값과 빌드 시각을 `io/dwg/version.properties`와 매니페스트에 넣습니다. 다른 곳에 버전 숫자를 따로 적지 않습니다.

## 숫자를 올리는 기준

판매하는 것은 **변환 명령**과 **Java API** 둘입니다. 둘 중 하나라도 해당하면 그 숫자를 올립니다.

| 올리는 숫자 | 언제 | 예 |
|---|---|---|
| 수 (`0.1.0` → `0.1.1`) | 사용법이 그대로인 버그 수정 | 어떤 도면을 못 읽던 것을 고침, 잘못 그리던 선을 고침, 메모리 사용을 줄임 |
| 부 (`0.1.x` → `0.2.0`) | 기능 추가. 기존 사용법은 그대로 동작 | 새 명령 옵션, 새 출력 형식, 새로 읽는 엔티티 종류, 새 공개 메서드 |
| 주 (`0.x` → `1.0.0`, 이후 `1.x` → `2.0.0`) | 기존 사용법이 깨지는 변경 | 명령 옵션의 이름이나 뜻 변경, 기본 출력 크기 변경, 공개 메서드의 삭제나 시그니처 변경, 최소 Java 버전 상향 |

**1.0.0 전(0.x):** 사용법이 깨지는 변경도 **부**를 올려 냅니다(`0.1.x` → `0.2.0`). 수만 올린 버전은 1.0.0 전에도 사용법이 그대로입니다. 그래서 고객은 `0.1.x` 안에서는 안심하고 바꿔 쓸 수 있습니다. 깨지는 변경은 CHANGELOG에 **바뀐 사용법**으로 따로 적습니다.

**1.0.0:** 명령 옵션과 공개 API를 더 바꾸지 않겠다고 약속할 수 있을 때 냅니다.

**출력 그림:** 같은 도면을 같은 옵션으로 그린 결과가 달라지는 것도 변경입니다. 버그 수정으로 달라지면 **수**, 기본 크기·색·여백처럼 의도된 모습을 바꾸면 **부**를 올립니다(1.0.0 이후에는 **주**).

## 출시 사이의 빌드: `-SNAPSHOT`

- **출시 직후:** pom의 버전을 다음 예정 버전에 `-SNAPSHOT`을 붙인 값으로 바꿉니다(예: `0.1.1-SNAPSHOT`).
- **개발 빌드:** 그 사이에 만든 jar는 모두 `-SNAPSHOT`입니다. 버그 보고에 `-SNAPSHOT`이 보이면 출시본이 아니라는 뜻이고, 빌드 시각으로 어느 빌드인지 구분합니다.
- **고객에게 주는 jar:** `-SNAPSHOT`이 없는 출시본만 줍니다.
- **나중에 바꾸기:** 다음 버전이 수가 아니라 부나 주가 되면, 출시할 때 숫자를 바꾸면 됩니다.

## 출시 절차

1. **CHANGELOG.md 정리:** "다음 버전" 절의 제목을 출시할 버전과 날짜로 바꿉니다. 바뀐 사용법이 있으면 맨 앞에 둡니다.
2. **pom 버전:** `pom.xml`의 `<version>`에서 `-SNAPSHOT`을 뗍니다. `examples/`의 의존성 버전도 같이 맞춥니다.
3. **빌드와 확인:** `mvn clean package`로 테스트를 통과시키고, `java -jar target/jdwgparser-X.Y.Z.jar --version`이 그 버전을 출력하는지 봅니다.
   - **체크섬:** `target` 폴더에서 `jdwgparser-X.Y.Z.jar.sha256`을 만듭니다. 이 jar와 `.sha256` 파일을 함께 올리고 보관합니다.
     ```bash
     cd target
     sha256sum jdwgparser-X.Y.Z.jar > jdwgparser-X.Y.Z.jar.sha256     # Linux, macOS, Git Bash
     ```
     ```powershell
     cd target                                                         # Windows PowerShell: 같은 형식(소문자 해시, 공백 둘, 파일 이름)
     $f = 'jdwgparser-X.Y.Z.jar'; $h = (Get-FileHash $f -Algorithm SHA256).Hash.ToLower(); [IO.File]::WriteAllText("$PWD\$f.sha256", "$h  $f`n")
     ```
     만든 파일은 `sha256sum -c jdwgparser-X.Y.Z.jar.sha256`(Git Bash 등)로 확인할 수 있습니다. `OK`가 나오면 됩니다.
4. **커밋과 태그:** 커밋하고 `vX.Y.Z` 태그를 붙입니다(예: `git tag -a v0.1.0 -m "jDwgParser 0.1.0"`). 출시본의 소스는 이 태그로 찾습니다.
5. **배포와 보관:** jar와 `.sha256`을 GitHub Releases의 `vX.Y.Z`에 올립니다. 고객에게 준 jar는 버전별로 보관해 두었다가, 버그 보고가 오면 같은 jar로 재현합니다.
6. **다음 개발 버전:** pom을 다음 버전 `-SNAPSHOT`으로 바꾸고 CHANGELOG에 빈 "다음 버전" 절을 만듭니다.

## 버그 보고에 받을 것

1. **버전 줄:** `--version`의 출력 한 줄. 변환이 실패하면 명령이 같은 줄을 출력합니다.
2. **실행한 명령:** 옵션을 포함한 전체 명령. API라면 호출한 코드.
3. **메시지:** 명령이 출력한 `failed ...` 줄이나 예외의 스택 트레이스.
4. **도면 파일:** 가능하면 파일 자체. 보낼 수 없으면 DWG 버전(예: AutoCAD 2018)과 파일 크기.
5. **기대한 결과와 실제 결과:** 그림이 틀렸다면 무엇이 어떻게 다른지, 가능하면 AutoCAD 화면과 출력 PNG.

받은 보고는 버전 줄로 해당 태그의 소스와 보관한 jar를 찾아 재현합니다. 고친 버전이 나오면 CHANGELOG에 적습니다.
