D=/usr/lib/x86_64-linux-gnu
export LIBGL_ALWAYS_SOFTWARE=1 EGL_PLATFORM=surfaceless
java --enable-preview -Djava.awt.headless=true --enable-native-access=ALL-UNNAMED -Degl=$D/libEGL.so.1 -Dgles=$D/libGLESv2.so.2 -Dfr=/tmp/t/Roboto-Regular.ttf -Dfm=/tmp/t/Roboto-Medium.ttf -cp /tmp/s:/tmp/c "$@"
