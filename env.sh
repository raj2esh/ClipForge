# ClipForge build environment: reuses the DocuSmart toolchain (JDK 21, Gradle, Android SDK) read-only.
export CF=$HOME/RJ/ClipForge
export TC=$HOME/RJ/DocuSmart/toolchain
export JAVA_HOME=$TC/jdk-21.0.13+9
export ANDROID_HOME=$TC/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
export GRADLE_USER_HOME=$CF/.gradle-home
export ANDROID_USER_HOME=$CF/.android-user-home
export PATH=$JAVA_HOME/bin:$TC/gradle-9.8.2/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH
