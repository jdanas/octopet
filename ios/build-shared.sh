#!/bin/sh
# Xcode runs this before compiling Swift. It builds the shared Kotlin code into Shared.framework.
set -e

# Xcode doesn't load your shell profile, so look for a JDK in the usual places.
if [ -z "$JAVA_HOME" ]; then
    for home in \
        "$(/usr/libexec/java_home -v 17+ 2>/dev/null || true)" \
        "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
        /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home \
        /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
        /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
    do
        if [ -n "$home" ] && [ -x "$home/bin/java" ]; then
            export JAVA_HOME="$home"
            break
        fi
    done
fi
if [ -z "$JAVA_HOME" ]; then
    echo "error: Octopet needs Java 17 or newer to build. Install it with: brew install openjdk@21"
    exit 1
fi

cd "$SRCROOT/../android"
./gradlew :shared:embedAndSignAppleFrameworkForXcode
