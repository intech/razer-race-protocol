# Build image for the APK: Gradle 8.11 (AGP 8.7.3 needs Gradle >= 8.9) + JDK 17 + Android SDK 35.
# Usage:
#   docker build -t kraken-build .
#   docker run --rm --user "$(id -u):$(id -g)" \
#     -e HOME=/gradle-home -e GRADLE_USER_HOME=/gradle-home/.gradle \
#     -e ANDROID_USER_HOME=/gradle-home/.android \
#     -v "$PWD:/project" -v "$PWD/.gradle-docker:/gradle-home" \
#     -w /project kraken-build gradle :app:assembleDebug --no-daemon
# ANDROID_USER_HOME is required: AGP looks for debug.keystore through it, not $HOME.
# Without a persistent key every build is signed with a new key, and
# adb install -r over the previous version fails with INSTALL_FAILED_UPDATE_INCOMPATIBLE.
# APK: app/build/outputs/apk/debug/app-debug.apk
FROM gradle:8.11-jdk17

ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=$ANDROID_HOME
ENV PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin

# Pinned: commandlinetools-linux 11076708 (12.0)
ARG CMDLINE_TOOLS_VERSION=11076708
# Pinned: commandlinetools-linux 11076708 (12.0)
ARG CMDLINE_TOOLS_VERSION=11076708

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl unzip \
    && rm -rf /var/lib/apt/lists/*

RUN mkdir -p "$ANDROID_HOME/cmdline-tools" \
    && curl -fsSL -o /tmp/cmdline-tools.zip \
        "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" \
    && unzip -q /tmp/cmdline-tools.zip -d "$ANDROID_HOME/cmdline-tools" \
    && mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest" \
    && rm /tmp/cmdline-tools.zip

# compileSdk 35 + build-tools 34.0.0 — the default AGP 8.7 asks for
# (app/build.gradle sets no buildToolsVersion, so AGP requests exactly 34.0.0)
RUN yes | sdkmanager --licenses > /dev/null \
    && sdkmanager "platforms;android-35" "build-tools;34.0.0" \
    && chmod -R a+rX "$ANDROID_HOME"

WORKDIR /project
