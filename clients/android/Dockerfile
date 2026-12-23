# Builds and signs the release APKs: the client (app) and its introducer.
#
# In a container rather than on the runner, so the runner needs docker
# and nothing else, and a developer can reproduce exactly what CI did
# without installing an SDK.
#
# Screenshots of every screen and both widgets (phone and tablet, light,
# dark and her), from JVM tests on a recorded board: Roborazzi on
# Robolectric Native Graphics, no emulator:
#
#     docker buildx build --target android-screenshots-export \
#       --output type=local,dest=./screenshots \
#       --progress=plain --file clients/android/Dockerfile clients/android
#
# The signed release APKs:
#
#     docker buildx build \
#       --target android-export \
#       --secret id=keystore,src=./release.jks \
#       --secret id=keystore_password,src=./keystore.pass \
#       --output type=local,dest=./apk \
#       --progress=plain \
#       --file clients/android/Dockerfile clients/android
#
# Run from the repository root. The build context is `clients/android`, not the
# repository: the app needs nothing from outside it, and the root
# .dockerignore in several of these repos excludes `android/` so the
# service image doesn't drag the Gradle wrapper and SDK caches along.
# With a repo-root context BuildKit is handed a tree with the app
# filtered out of it, and the COPY below fails as a bare glob error
# with no step log to explain itself.

# JDK 21 rather than 17, and a current cmdline-tools: AGP 9.2 / Gradle
# 9.4 here, compiling against android-36.1. The 2024-era tools pinned
# by the other apps in this family predate that platform.
ARG JDK_IMAGE=eclipse-temurin:21-jdk

FROM ${JDK_IMAGE} AS sdk

# Pinned. `…_latest.zip` is a moving target under a cache that has no
# way to notice it moved.
ARG CMDLINE_TOOLS=commandlinetools-linux-13114758_latest.zip
ARG ANDROID_PLATFORM=36.1
ARG BUILD_TOOLS=36.1.0

ENV ANDROID_HOME=/opt/android-sdk \
    DEBIAN_FRONTEND=noninteractive

RUN apt-get update \
 && apt-get install -y --no-install-recommends unzip curl ca-certificates \
 && rm -rf /var/lib/apt/lists/*

RUN mkdir -p "${ANDROID_HOME}/cmdline-tools" \
 && curl -fsSL "https://dl.google.com/android/repository/${CMDLINE_TOOLS}" -o /tmp/tools.zip \
 && unzip -q /tmp/tools.zip -d "${ANDROID_HOME}/cmdline-tools" \
 && mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest" \
 && rm /tmp/tools.zip

ENV PATH="${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${PATH}"

# `yes |` because sdkmanager prompts per licence and there is no
# non-interactive flag that covers all of them.
RUN yes | sdkmanager --licenses > /dev/null \
 && sdkmanager --install \
      "platforms;android-${ANDROID_PLATFORM}" \
      "build-tools;${BUILD_TOOLS}" \
      "platform-tools" > /dev/null

# ── dependencies ─────────────────────────────────────────────────────
#
# Build files only, so the ~200 MB of Gradle and Maven downloads cache
# as one layer that survives every change to the Kotlin sources.

FROM sdk AS deps

WORKDIR /src
COPY gradle ./gradle
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY app/build.gradle.kts ./app/
COPY introducer/build.gradle.kts ./introducer/

RUN echo "sdk.dir=${ANDROID_HOME}" > local.properties

# A task that resolves the whole dependency graph without needing the
# sources. `--no-daemon` because a daemon outliving the RUN is just a
# process the image has to reap.
RUN ./gradlew --no-daemon :app:dependencies :introducer:dependencies \
      --configuration releaseRuntimeClasspath > /dev/null \
 || echo "dependency warm-up failed; the build below will fetch them"

# ── screenshots ──────────────────────────────────────────────────────
#
# Record mode: pictures, not a comparison, so nothing here fails on a
# changed pixel; only a screen that won't render fails it. Off `deps`, so
# the release build never waits on it. Robolectric fetches its
# android-all jar for SDK 34 on the first run.

FROM deps AS android-screenshots

COPY app ./app
COPY introducer ./introducer

# The mirror sometimes answers the Robolectric runtime jars with a 429;
# each CI run starts a fresh builder, so nothing is cached between runs.
# Three tries, a minute apart, before giving up.
RUN for try in 1 2 3; do \
      ./gradlew --no-daemon :app:testDebugUnitTest :introducer:testDebugUnitTest -Pscreenshots && break; \
      [ "$try" = 3 ] && exit 1; \
      echo "screenshots: try $try failed, again in 60s"; sleep 60; \
    done \
 && cp -r introducer/build/outputs/roborazzi/. app/build/outputs/roborazzi/ \
 && find app/build/outputs/roborazzi -name '*.png' | sort

FROM scratch AS android-screenshots-export
COPY --from=android-screenshots /src/app/build/outputs/roborazzi/ /

# ── build ────────────────────────────────────────────────────────────

FROM deps AS build

ARG BUILD_TOOLS=36.1.0

# A container build inherits nothing from the runner's environment, so
# the version has to be handed in explicitly. Without these, Gradle's
# getenv lookups come back empty inside here and every run builds
# versionCode 1 — the same filename with different bytes, which the
# registry refuses with a 409.
#
# Declared in this stage rather than at the top so they don't invalidate
# the SDK and dependency layers, which is most of the build time.
ARG GITHUB_RUN_NUMBER
ARG SOURCE_DATE_EPOCH
ARG RELEASE_VERSION
ENV GITHUB_RUN_NUMBER=${GITHUB_RUN_NUMBER} \
    SOURCE_DATE_EPOCH=${SOURCE_DATE_EPOCH} \
    RELEASE_VERSION=${RELEASE_VERSION}

COPY app ./app
COPY introducer ./introducer

RUN echo "building versionCode=${GITHUB_RUN_NUMBER:-1}" \
 && ./gradlew --no-daemon :app:assembleRelease :introducer:assembleRelease

# Sign as a separate step from Gradle so the keystore never reaches a
# build script, a Gradle cache, or an image layer. BuildKit secrets are
# mounted for the life of one RUN and are not committed.
#
# zipalign before apksigner, not after: aligning rewrites offsets, and
# doing it to an already-signed APK invalidates the v2 signature that
# covers them.
#
# No --key-pass. apksigner reads each `file:` password as a *sequential*
# read from that file, so passing the same one-line file to both
# --ks-pass and --key-pass makes the second read hit EOF:
#
#   Failed to read Key "…" password: end of file reached
#
# Omitted, the key password defaults to the store password, which is
# what PKCS12 keystores use anyway.
RUN --mount=type=secret,id=keystore,target=/tmp/release.jks \
    --mount=type=secret,id=keystore_password,target=/tmp/keystore.pass \
    set -eu; \
    tools="${ANDROID_HOME}/build-tools/${BUILD_TOOLS}"; \
    mkdir -p /out; \
    for module in app introducer; do \
      unsigned="$module/build/outputs/apk/release/$module-release-unsigned.apk"; \
      "${tools}/zipalign" -p -f 4 "$unsigned" /tmp/aligned.apk; \
      "${tools}/apksigner" sign \
        --ks /tmp/release.jks \
        --ks-pass "file:/tmp/keystore.pass" \
        --out "/out/$module-release.apk" \
        /tmp/aligned.apk; \
      "${tools}/apksigner" verify --print-certs "/out/$module-release.apk"; \
    done

# ── export ───────────────────────────────────────────────────────────
#
# FROM scratch, so `--output type=local` lands the APKs and nothing else.

FROM scratch AS android-export
COPY --from=build /out/ /
