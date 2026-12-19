#!/bin/bash
set -e
SDK=/home/user/android-sdk
BT=$SDK/build-tools/33.0.2
JAR=$SDK/platforms/android-33/android.jar
JAVA=/home/user/jdk17/bin/java
JAVAC=/home/user/jdk17/bin/javac
KEYTOOL=/home/user/jdk17/bin/keytool
VER=1.0.207
VC=208
OUT=build
PKG=com.thinker.photomark
LIBS=$(pwd)/libs
LIBRES=$(pwd)/libs-res
LIBJARS=$(ls $LIBS/*.jar | tr '\n' ':')
rm -rf $OUT && mkdir -p $OUT/compiled $OUT/gen $OUT/classes

echo "[1/8] aapt2 compile（app + CameraX/AndroidX 库资源）"
$BT/aapt2 compile --dir res -o $OUT/compiled/app.zip
$BT/aapt2 compile --dir $LIBRES/camera-view -o $OUT/compiled/cameraview.zip
$BT/aapt2 compile --dir $LIBRES/core -o $OUT/compiled/core.zip

echo "[2/8] aapt2 link"
$BT/aapt2 link -o $OUT/base.apk -I $JAR \
  --manifest AndroidManifest.xml \
  --java $OUT/gen \
  --min-sdk-version 26 --target-sdk-version 33 \
  --version-code ${VC} --version-name ${VER} \
  -R $OUT/compiled/app.zip -R $OUT/compiled/cameraview.zip -R $OUT/compiled/core.zip \
  --extra-packages androidx.camera.view --extra-packages androidx.core \
  --auto-add-overlay

echo "[3/8] javac"
find java $OUT/gen -name '*.java' > $OUT/srcs.txt
$JAVAC -source 17 -target 17 -nowarn -d $OUT/classes \
  -classpath "$JAR:$LIBJARS" @$OUT/srcs.txt 2>&1 | tee $OUT/javac.log | grep -v "^Note" || true
if grep -q "error:" $OUT/javac.log; then echo "!! javac 有错误，终止"; exit 1; fi
if [ ! -f $OUT/classes/com/thinker/photomark/MainActivity.class ]; then echo "编译失败"; exit 1; fi
if [ ! -f $OUT/classes/com/thinker/photomark/CameraActivity.class ]; then echo "CameraActivity 缺失"; exit 1; fi

echo "[4/8] d8（应用类 + CameraX 依赖）"
$BT/d8 --release --min-api 26 --lib $JAR --output $OUT \
  $(find $OUT/classes -name '*.class') $LIBS/*.jar >/dev/null

echo "[5/8] 打包 dex"
cd $OUT && cp base.apk unsigned.apk && zip -q -j unsigned.apk classes.dex && cd ..

echo "[6/8] zipalign"
$BT/zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk

echo "[7/8] 签名"
KS=$(cd ..; pwd)/keystore/pm.keystore
mkdir -p $(dirname $KS)
if [ ! -f $KS ]; then
  $KEYTOOL -genkeypair -v -keystore $KS -alias pm -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass photomark -keypass photomark \
    -dname "CN=PhotoMark, OU=Thinker, O=Thinker, L=Chengdu, ST=Sichuan, C=CN" >/dev/null 2>&1
fi
$BT/apksigner sign --ks $KS --ks-pass pass:photomark --key-pass pass:photomark \
  --out PhotoMark-v${VER}.apk $OUT/aligned.apk
echo "[8/8] 校验"
$BT/apksigner verify --print-certs PhotoMark-v${VER}.apk | head -4
echo "OK -> $(pwd)/PhotoMark-v${VER}.apk"
ls -lh PhotoMark-v${VER}.apk
