#!/usr/bin/env bash
#
# Trellis 统一构建 / 运行 / 测试入口（仓库根目录唯一的自定义脚本）
#
#   ./build.sh desktop                  构建 macOS 安装包（.app + .dmg）
#   ./build.sh desktop --launch         构建 .app 并直接启动它
#   ./build.sh desktop --run            编译并启动桌面应用
#   ./build.sh desktop --check          只编译桌面端
#   ./build.sh desktop --test           全量测试 + 架构断言 verifyKernelPurity
#   ./build.sh mobile                   出 debug APK（:app:mobile:assembleDebug）
#   ./build.sh mobile install           出 debug APK 并用 adb 安装到已连接的手机
#   ./build.sh mobile release           出 release APK（用 keystore.properties 的发布密钥签名）
#   ./build.sh mobile preview           电脑上开 390×844 窗口预览手机界面，可以真的点
#   ./build.sh mobile preview --seed    先灌一份演示数据再开窗
#   ./build.sh mobile --shots           不开窗，把各页面渲染成 PNG 到 build/preview
#   ./build.sh mobile --check           只编译安卓侧，不打包
#   ./build.sh gradle <task...>         自动定位 JDK 后把参数原样转发给 gradlew
#   ./build.sh --help                   显示这份说明
#
# 适用环境：macOS / Linux / WSL / Git Bash。desktop 打包（.app + .dmg）仅 macOS 支持。
# Windows 原生 PowerShell/cmd 没有 bash 时，直接用 .\gradlew.bat <task>（见 README）。
#
# 依赖：
#   - JDK 17（脚本自动查 JAVA_HOME、~/.jdks/jdk17、~/.dev/tools/jdk-*、仓库 .toolchain、
#     Homebrew、/usr/libexec/java_home、/usr/lib/jvm/*17* 等）；
#   - 安卓构建另需 Android SDK（脚本按 ANDROID_HOME / ANDROID_SDK_ROOT → 仓库根
#     local.properties 的 sdk.dir → Android Studio 默认路径的顺序查找并导出 ANDROID_HOME）。
#
set -uo pipefail
cd "$(dirname "$0")" || exit 1
ROOT="$(pwd)"

usage() {
    cat <<'MSG'
用法:
  ./build.sh desktop                  构建 macOS 安装包（.app + .dmg）
  ./build.sh desktop --launch         构建 .app 并直接启动它
  ./build.sh desktop --run            编译并启动桌面应用
  ./build.sh desktop --check          只编译桌面端
  ./build.sh desktop --test           全量测试 + 架构断言 verifyKernelPurity

  ./build.sh mobile                   出 debug APK，打印路径
  ./build.sh mobile install           出 debug APK 并 adb install -r 到已连接手机
  ./build.sh mobile release           出 release APK（用 keystore.properties 的发布密钥签名）
  ./build.sh mobile preview           电脑上开窗预览手机界面（390×844）
  ./build.sh mobile preview --seed    先灌演示数据再开窗
  ./build.sh mobile --shots           不开窗，渲染 PNG 到 build/preview
  ./build.sh mobile --check           只编译安卓侧

  ./build.sh gradle <task...>         自动找 JDK 后原样转发给 gradlew
  ./build.sh --help                   显示这份说明

环境变量:
  JAVA_HOME         指定 JDK 17；不设时脚本自动查找
  ANDROID_HOME      指定 Android SDK；不设时脚本自动查找
  ANDROID_SERIAL    连了多台设备时，mobile install 指定目标设备
  TRELLIS_SEED / TRELLIS_SHOT_DIR / TRELLIS_PREVIEW_HOME / TRELLIS_APPEARANCE
                    预览器环境变量，详见 docs/mobile.md
MSG
}

if [ "$#" -eq 0 ]; then
    usage
    exit 0
fi

case "$1" in
    -h|--help|help)
        usage
        exit 0
        ;;
esac

TARGET="$1"
shift
MODE=""
SEED=0
SHOTS=0
GRADLE_ARGS=()

case "$TARGET" in
    desktop)
        MODE="package"
        for arg in "$@"; do
            case "$arg" in
                ""|package|--package) MODE="package" ;;
                --launch|launch)      MODE="launch" ;;
                --run|run)            MODE="run" ;;
                --check|check)        MODE="check" ;;
                --test|test)          MODE="test" ;;
                -h|--help|help)       usage; exit 0 ;;
                *)
                    echo "desktop 未知参数：$arg" >&2
                    echo
                    usage >&2
                    exit 2
                    ;;
            esac
        done
        ;;
    mobile)
        for arg in "$@"; do
            case "$arg" in
                ""|debug)       MODE="debug" ;;
                install)        MODE="install" ;;
                release)        MODE="release" ;;
                preview)        MODE="preview" ;;
                --check|check)  MODE="check" ;;
                --seed|seed)    SEED=1 ;;
                --shots|shots)  SHOTS=1 ;;
                -h|--help|help) usage; exit 0 ;;
                *)
                    echo "mobile 未知参数：$arg" >&2
                    echo
                    usage >&2
                    exit 2
                    ;;
            esac
        done
        if [ -z "$MODE" ]; then
            if [ "$SEED" = 1 ] || [ "$SHOTS" = 1 ]; then
                MODE="preview"
            else
                MODE="debug"
            fi
        fi
        if [ "$SEED" = 1 ] && [ "$MODE" != "preview" ]; then
            echo "--seed 只能和 preview 一起用（例如：./build.sh mobile preview --seed）。" >&2
            exit 2
        fi
        if [ "$SHOTS" = 1 ] && [ "$MODE" != "preview" ]; then
            echo "--shots 只能和 preview 一起用（例如：./build.sh mobile preview --shots）。" >&2
            exit 2
        fi
        ;;
    gradle)
        if [ "$#" -eq 0 ]; then
            echo "用法: ./build.sh gradle <gradle task...>" >&2
            exit 2
        fi
        GRADLE_ARGS=("$@")
        MODE="gradle"
        ;;
    *)
        echo "未知目标：${TARGET}（可用：desktop / mobile / gradle）" >&2
        echo
        usage >&2
        exit 2
        ;;
esac

OS="$(uname -s)"
if [ "$TARGET" = "desktop" ] && { [ "$MODE" = "package" ] || [ "$MODE" = "launch" ]; } && [ "$OS" != "Darwin" ]; then
    echo "desktop 打包（.app + .dmg）只支持 macOS；其他系统请用 ./build.sh desktop --run 或 ./build.sh gradle <task>。" >&2
    exit 1
fi

# ---------------------------------------------------------------- JDK 17 ----
java_bin_in() {
    if [ -x "$1/bin/java" ] && [ ! -d "$1/bin/java" ]; then
        printf '%s\n' "$1/bin/java"
        return 0
    fi
    if [ -x "$1/bin/java.exe" ] && [ ! -d "$1/bin/java.exe" ]; then
        printf '%s\n' "$1/bin/java.exe"
        return 0
    fi
    return 1
}

java_major() {
    "$1" -version 2>&1 | sed -n 's/^[^"]*version "\([0-9][0-9]*\)\..*/\1/p' | head -1
}

find_jdk17() {
    local candidates=("") cand home bin
    [ -n "${JAVA_HOME:-}" ] && candidates+=("$JAVA_HOME")
    for cand in \
        "$HOME/.jdks/jdk17" \
        "$HOME"/.jdks/jdk-17* \
        "$HOME"/.jdks/jdk17* \
        "$HOME"/.dev/tools/jdk-* \
        "$ROOT"/.toolchain/jdk-17*/Contents/Home \
        "$ROOT"/.toolchain/jdk-17* \
        /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
        /opt/homebrew/opt/openjdk@17 \
        /usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home \
        "$HOME"/Library/Java/JavaVirtualMachines/*17*/Contents/Home \
        /Library/Java/JavaVirtualMachines/*17*/Contents/Home \
        /opt/homebrew/Cellar/openjdk@17/*/libexec/openjdk.jdk/Contents/Home \
        /usr/lib/jvm/*17*
    do
        [ -e "$cand" ] && candidates+=("$cand")
    done
    if [ "$OS" = "Darwin" ]; then
        home="$(/usr/libexec/java_home -v 17 2>/dev/null)" && [ -n "$home" ] && candidates+=("$home")
    fi

    for cand in "${candidates[@]}"; do
        [ -n "$cand" ] || continue
        bin="$(java_bin_in "$cand")" || continue
        if [ "$(java_major "$bin")" = "17" ]; then
            printf '%s\n' "$cand"
            return 0
        fi
    done
    return 1
}

if ! JDK_HOME="$(find_jdk17)"; then
    cat >&2 <<'MSG'
找不到 JDK 17。安装方式二选一：

  1) macOS：brew install --cask temurin@17      （或 brew install openjdk@17）
     Linux：sudo apt install -y openjdk-17-jdk-headless
     其他平台：https://adoptium.net/temurin/releases/?version=17

  2) 已经有 JDK 17：export JAVA_HOME=<JDK 17 目录>

装完重跑本脚本。
MSG
    exit 1
fi

export JAVA_HOME="$JDK_HOME"
export PATH="$JAVA_HOME/bin:$PATH"
echo "JDK: $(java -version 2>&1 | head -1)"
echo "JAVA_HOME: $JAVA_HOME"

# ------------------------------------------------------------ Android SDK ----
sdk_looks_valid() {
    [ -d "$1" ] && { [ -d "$1/platforms" ] || [ -d "$1/build-tools" ] || [ -d "$1/cmdline-tools" ]; }
}

find_android_sdk() {
    local cand dir
    for cand in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
        [ -n "$cand" ] || continue
        sdk_looks_valid "$cand" && { printf '%s\n' "$cand"; return 0; }
    done
    if [ -f "$ROOT/local.properties" ]; then
        dir="$(sed -n 's/^[[:space:]]*sdk\.dir[[:space:]]*=[[:space:]]*//p' "$ROOT/local.properties" | tail -1 | tr -d '\r' | sed 's/[[:space:]]*$//')"
        if [ -n "$dir" ] && [ -d "$dir" ]; then
            printf '%s\n' "$dir"
            return 0
        fi
    fi
    for cand in \
        "$HOME/Library/Android/sdk" \
        "$HOME/Android/Sdk" \
        "$HOME/AppData/Local/Android/Sdk" \
        "/opt/homebrew/share/android-commandlinetools" \
        "/usr/local/share/android-commandlinetools"
    do
        sdk_looks_valid "$cand" && { printf '%s\n' "$cand"; return 0; }
    done
    return 1
}

ANDROID_SDK="$(find_android_sdk)" || ANDROID_SDK=""
if [ -n "$ANDROID_SDK" ]; then
    export ANDROID_HOME="$ANDROID_SDK"
    export ANDROID_SDK_ROOT="$ANDROID_SDK"
    [ "$TARGET" = "mobile" ] && echo "ANDROID_HOME: $ANDROID_HOME"
fi
if [ "$TARGET" = "mobile" ] && [ -z "$ANDROID_SDK" ]; then
    if [ "$MODE" = "preview" ]; then
        echo "提示：没找到 Android SDK；预览器是 JVM 模块，一般不依赖它。"
    else
        cat >&2 <<'MSG'
找不到 Android SDK。三选一：

  1) 装 Android Studio（首次启动会装 SDK，macOS 默认在 ~/Library/Android/sdk）
  2) 已有 SDK：export ANDROID_HOME=/path/to/sdk，或在仓库根目录写 local.properties：
       sdk.dir=/path/to/sdk
  3) 只装命令行工具：macOS 可 brew install --cask android-commandlinetools
     然后 sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"

装完重跑本脚本。
MSG
        exit 1
    fi
fi

# ------------------------------------------------------------- 基础检查 ----
if [ ! -x gradlew ]; then
    chmod +x gradlew 2>/dev/null || true
fi
if [ ! -x gradlew ]; then
    echo "gradlew 不可执行，且 chmod 失败：$ROOT/gradlew" >&2
    exit 1
fi

need_gb=3
if [ "$TARGET" = "desktop" ] && { [ "$MODE" = "package" ] || [ "$MODE" = "launch" ]; }; then
    need_gb=6
fi
case "$TARGET:$MODE" in
    desktop:package|desktop:launch|mobile:debug|mobile:install|mobile:release)
        free_gb="$(df -Pk "$ROOT" | awk 'NR==2 {printf "%.0f", $4/1024/1024}')"
        if [ "${free_gb:-0}" -lt "$need_gb" ]; then
            echo "警告：当前磁盘只剩 ${free_gb}GB，构建/打包可能失败（建议 ≥ ${need_gb}GB）。" >&2
        fi
        ;;
esac

fail_hint() {
    cat >&2 <<'MSG'

构建/启动失败。常见原因（按顺序排查）：
  1. Android SDK：Gradle 报 "SDK location not found" 时，在仓库根写 local.properties：
       sdk.dir=/path/to/sdk
     缺 platforms;android-35 / build-tools;35.0.0 时，用 Android Studio 的 SDK Manager 安装，
     或 sdkmanager "platforms;android-35" "build-tools;35.0.0"。
  2. 依赖下载超时/TLS：settings.gradle.kts 已把阿里云 public 镜像放在官方源前面；
     仍然失败就挂代理或重试，或先执行 ./gradlew --stop。
  3. JDK 不是 17：脚本会自动找 17；也可以手动 export JAVA_HOME=<JDK 17 目录>。
  4. 应用/预览器开着的时候又去编译：先关掉窗口再重跑。
MSG
}

# ---------------------------------------------------------------- 执行 ----
case "$TARGET" in
    desktop)
        case "$MODE" in
            check)
                "$ROOT/gradlew" :app:desktop:compileKotlin --console=plain
                status=$?
                [ "$status" -ne 0 ] && fail_hint
                exit "$status"
                ;;
            test)
                "$ROOT/gradlew" check --console=plain
                status=$?
                [ "$status" -ne 0 ] && fail_hint
                exit "$status"
                ;;
            run)
                # WSLg 环境补齐（仅 Linux 且存在 /mnt/wslg 时）。
                if [ "$OS" = "Linux" ] && [ -d /mnt/wslg ]; then
                    if [ -z "${DISPLAY:-}" ]; then
                        export DISPLAY=:0
                    fi
                    export WAYLAND_DISPLAY="${WAYLAND_DISPLAY:-wayland-0}"
                    if [ -z "${XDG_RUNTIME_DIR:-}" ] || [ ! -d "${XDG_RUNTIME_DIR:-}" ]; then
                        export XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir
                    fi
                    if [ ! -S "/tmp/.X11-unix/X${DISPLAY#:}" ] && [ ! -S "/mnt/wslg/.X11-unix/X${DISPLAY#:}" ]; then
                        cat >&2 <<'MSG'
连不上显示服务。

  WSLg 没在跑。检查 Windows 的 C:\Users\<你>\.wslconfig：

      [wsl2]
      guiApplications=true

  改完之后在 Windows PowerShell 里执行：

      wsl --shutdown

  等十秒，WSL 再启动时 WSLg 就会起来，然后重新跑这个脚本。
MSG
                        exit 1
                    fi
                    # WSLg 没有硬件 OpenGL：Skiko 会尝试建 GL 上下文并失败（RenderException）。
                    if [ -z "${SKIKO_RENDER_API:-}" ]; then
                        export SKIKO_RENDER_API=SOFTWARE_FAST
                        echo "(WSLg 环境：使用软件渲染 SKIKO_RENDER_API=SOFTWARE_FAST)"
                    fi
                elif [ "$OS" = "Linux" ] && [ -z "${DISPLAY:-}" ] && [ -z "${WAYLAND_DISPLAY:-}" ]; then
                    echo "提示：当前 Linux 环境没有 DISPLAY/WAYLAND_DISPLAY，桌面窗口可能打不开（WSL 请确认已启用 WSLg）。" >&2
                fi

                echo
                echo "启动中：窗口关闭后命令才返回；应用开着的时候不要再编译（见 README 的「铁律」）。"
                "$ROOT/gradlew" :app:desktop:run --console=plain
                status=$?
                [ "$status" -ne 0 ] && fail_hint
                exit "$status"
                ;;
            launch)
                "$ROOT/gradlew" :app:desktop:createDistributable --console=plain
                status=$?
                if [ "$status" -ne 0 ]; then
                    fail_hint
                    exit "$status"
                fi
                app_path="$(ls -d "$ROOT"/app/desktop/build/compose/binaries/main/app/*.app 2>/dev/null | head -1)"
                if [ -z "$app_path" ]; then
                    echo "构建成功，但没找到 .app；应该在 app/desktop/build/compose/binaries/main/app/ 下。" >&2
                    exit 1
                fi
                echo
                echo "构建完成：$app_path"
                echo "启动   ：open \"$app_path\""
                echo
                if ! open "$app_path"; then
                    echo "自动启动失败，手动执行上面那条 open 命令。" >&2
                    exit 1
                fi
                echo "已启动。"
                echo "注意：open 不继承当前终端的环境变量（TRELLIS_HOME / TRELLIS_TAB 等）。"
                echo "      要用演示数据目录：TRELLIS_HOME=/tmp/trellis-demo \"$app_path/Contents/MacOS/Trellis\""
                echo "      或者继续用 ./build.sh desktop --run（gradlew run，带环境变量）。"
                ;;
            package)
                "$ROOT/gradlew" :app:desktop:createDistributable :app:desktop:packageDmg --console=plain
                status=$?
                if [ "$status" -ne 0 ]; then
                    echo
                    echo "打包失败。如果 jpackage/hdiutil 报错，先执行 ./gradlew --stop 再重试。" >&2
                    exit "$status"
                fi
                app_path="$(ls -d "$ROOT"/app/desktop/build/compose/binaries/main/app/*.app 2>/dev/null | head -1)"
                dmg_path="$(ls -d "$ROOT"/app/desktop/build/compose/binaries/main/dmg/*.dmg 2>/dev/null | head -1)"
                echo
                echo "构建完成："
                [ -n "$app_path" ] && echo "  .app : $app_path  ($(du -sh "$app_path" | cut -f1))"
                [ -n "$dmg_path" ] && echo "  .dmg : $dmg_path  ($(du -sh "$dmg_path" | cut -f1))"
                [ -n "$dmg_path" ] && echo "  安装 : open \"$dmg_path\""
                [ -n "$app_path" ] && echo "  启动 : open \"$app_path\""
                echo
                echo "注意：本地构建是 ad-hoc 签名，本机可开；分发到别人的 Mac 需要"
                echo "      Developer ID 签名 + 公证（notarize），否则会被 Gatekeeper 拦。"
                ;;
        esac
        ;;
    mobile)
        case "$MODE" in
            check)
                echo
                echo "只编译安卓侧：:app:mobile:compileDebugKotlin"
                "$ROOT/gradlew" :app:mobile:compileDebugKotlin --console=plain
                status=$?
                [ "$status" -ne 0 ] && fail_hint
                exit "$status"
                ;;
            debug|install)
                "$ROOT/gradlew" :app:mobile:assembleDebug --console=plain
                status=$?
                if [ "$status" -ne 0 ]; then
                    fail_hint
                    exit "$status"
                fi
                APK="$ROOT/app/mobile/build/outputs/apk/debug/mobile-debug.apk"
                if [ ! -f "$APK" ]; then
                    echo "构建成功，但没找到 APK：$APK" >&2
                    exit 1
                fi
                echo
                echo "APK: $APK  ($(du -h "$APK" | cut -f1))"
                if [ "$MODE" = "debug" ]; then
                    echo "把它拷到手机上安装，或者用数据线连上手机后执行：./build.sh mobile install"
                    exit 0
                fi

                # ---- install：优先用 Android SDK 自带的 adb ----
                ADB=""
                for cand in "$ANDROID_HOME/platform-tools/adb" "$ANDROID_HOME/platform-tools/adb.exe"; do
                    if [ -x "$cand" ] && [ ! -d "$cand" ]; then
                        ADB="$cand"
                        break
                    fi
                done
                if [ -z "$ADB" ] && command -v adb >/dev/null 2>&1; then
                    ADB="$(command -v adb)"
                fi
                if [ -z "$ADB" ]; then
                    echo "没找到 adb：$ANDROID_HOME/platform-tools/adb" >&2
                    echo "在 Android Studio 的 SDK Manager → SDK Tools 里装 Platform-Tools，或核对 ANDROID_HOME。" >&2
                    exit 1
                fi
                if [ -n "${ANDROID_SERIAL:-}" ]; then
                    echo "安装到设备：$ANDROID_SERIAL"
                fi
                echo "安装中：\"$ADB\" install -r \"$APK\""
                "$ADB" install -r "$APK"
                status=$?
                if [ "$status" -ne 0 ]; then
                    cat >&2 <<'MSG'

adb 安装失败。常见原因：
  - 手机没开「USB 调试」或没在弹窗里点「允许」；
  - `adb devices` 显示 unauthorized：在手机上点允许后再跑一次；
  - 连了多台设备：先 export ANDROID_SERIAL=<设备序列号> 再重跑。
MSG
                    exit "$status"
                fi
                echo "已安装到手机。"
                ;;
            release)
                if [ ! -f "$ROOT/keystore.properties" ]; then
                    echo "缺少 keystore.properties：release 必须用发布密钥签名。" >&2
                    echo "请先生成 Android 发布密钥并配置根目录 keystore.properties（步骤见 docs/mobile.md）。" >&2
                    exit 1
                fi
                "$ROOT/gradlew" :app:mobile:assembleRelease --console=plain
                status=$?
                if [ "$status" -ne 0 ]; then
                    fail_hint
                    exit "$status"
                fi
                APK="$ROOT/app/mobile/build/outputs/apk/release/mobile-release.apk"
                if [ ! -f "$APK" ]; then
                    echo "构建成功，但没找到 APK：$APK" >&2
                    exit 1
                fi
                echo
                echo "APK: $APK  ($(du -h "$APK" | cut -f1))"
                echo "release 使用 keystore.properties 指定的发布密钥签名（密钥与口令不入库）。"
                echo "升级安装必须使用同一把密钥：请备份密钥文件与口令。"
                ;;
            preview)
                if [ "$SHOTS" = 1 ]; then
                    export TRELLIS_SHOT_DIR="$ROOT/build/preview"
                    [ "$SEED" = 1 ] && export TRELLIS_SEED=1
                    echo
                    echo "离屏出图：${TRELLIS_SHOT_DIR}（不打开窗口）"
                    "$ROOT/gradlew" :app:mobile-preview:run --console=plain
                    status=$?
                    if [ "$status" -ne 0 ]; then
                        fail_hint
                        exit "$status"
                    fi
                    echo
                    echo "完成：PNG 在 $TRELLIS_SHOT_DIR"
                else
                    [ "$SEED" = 1 ] && export TRELLIS_SEED=1
                    echo
                    echo "启动预览器中：窗口关闭后命令才返回；窗口开着的时候不要再编译。"
                    "$ROOT/gradlew" :app:mobile-preview:run --console=plain
                    status=$?
                    if [ "$status" -ne 0 ]; then
                        fail_hint
                        exit "$status"
                    fi
                fi
                ;;
        esac
        ;;
    gradle)
        exec "$ROOT/gradlew" "${GRADLE_ARGS[@]}"
        ;;
esac
