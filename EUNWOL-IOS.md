# 은월 런처 iOS 설치 가이드

## 배포본

- Release: https://github.com/teddy-wooma/eunwol-ios/releases/tag/v1.0.76-ios.1
- IPA: `Eunwol-Launcher-iOS-1.0.76.ipa`
- 현재 IPA는 macOS 26 Intel + Xcode 26.5에서 Amethyst iOS 소스로 네이티브 빌드한 테스트 빌드입니다. (Run 51396580136, 2026-12-24 성공)
- SHA256: `d7362323bc3abb205709f9d31f72bbfa78e6de379aa4d1f002887433e50df698`

## 지원 환경

- iOS/iPadOS 14.0 이상
- 권장: iPhone XS 이상, iPad 10세대 이상
- 대상 테스트 기기: iPhone 16 Plus / iOS 27.2.1

## 설치

1. Windows/Mac에 AltStore 또는 SideStore를 설치합니다.
2. IPA 파일을 AltStore/SideStore로 설치합니다.
3. iPhone에서 개발자 모드를 켭니다.
4. iOS 27 JIT를 활성화합니다.
   - AltStore/SideStore JIT 또는 StikJIT/페어링 파일 방식을 사용합니다.
   - iOS 27.2.1은 최신 버전이므로 JIT 활성화 방식이 변경될 수 있습니다.
5. 앱을 실행하고 Microsoft 계정으로 로그인합니다.

## 게임 준비

1. 앱의 버전/프로필 화면에서 Minecraft `26.2`를 설치합니다.
2. Fabric Loader `0.20.1`을 설치합니다.
3. 프로필을 하나 만들고 `26.2`/Fabric을 선택합니다.
4. `Play`를 누릅니다.

Play 시 런처가 자동으로 수행하는 작업:

- 은월 백엔드 세션 시작 및 승인 확인
- `giraffemc.com:25565` 자동 접속 인수 적용
- 일반 배포 모드·리소스팩 다운로드
- 보안 모드 다운로드·AES-GCM 복호화
- `giraffe-updater.json` 자동 업데이트 비활성화
- `EUNWOL_MOD_TOKEN` 환경변수 주입
- 게임 시작 후 60초 간격 하트비트

## 제약사항

- App Store 배포 불가
- TrollStore는 iOS 14.0~16.6.1, 16.7 RC, 17.0에서만 사용 가능
- iPhone 16 Plus / iOS 27은 AltStore/SideStore + JIT 필요
- 현재 네이티브 UI는 Amethyst UI입니다. PC 스타일 랜딩 화면은 아직 적용되지 않았습니다.
- 실기기 설치/JIT/게임 실행 검증은 사용자 테스트가 필요합니다.

## 문제 확인

설치 또는 실행 오류가 발생하면 다음을 알려주세요.

- 설치 단계의 오류 메시지
- 앱 실행 직후 화면
- Play 후 멈춘 위치
- AltStore/SideStore 버전과 JIT 활성화 방식
