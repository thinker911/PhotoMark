#!/bin/bash
set -e
SDK=/home/user/android-sdk
BT=$SDK/build-tools/33.0.2
JAR=$SDK/platforms/android-33/android.jar
JAVA=/home/user/jdk17/bin/java
JAVAC=/home/user/jdk17/bin/javac
KEYTOOL=/home/user/jdk17/bin/keytool
VER=1.0.103
VC=104
OUT=build
PKG=com.thinker.photomark
rm -rf $OUT && mkdir -p $OUT/compiled $OUT/gen $OUT/classes

echo "[1/7] aapt2 compile"
$BT/aapt2 compile --dir res -o $OUT/compiled/res.zip

echo "[2/7] aapt2 link"
$BT/aapt2 link -o $OUT/base.apk -I $JAR \
  --manifest AndroidManifest.xml \
  --java $OUT/gen \
  --min-sdk-version 26 --target-sdk-version 33 \
  --version-code ${VC} --version-name ${VER} \
  -R $OUT/compiled/res.zip --auto-add-overlay

echo "[3/7] javac"
find java $OUT/gen -name '*.java' > $OUT/srcs.txt
$JAVAC -source 17 -target 17 -nowarn -d $OUT/classes \
  -classpath $JAR @$OUT/srcs.txt 2>&1 | tee $OUT/javac.log | grep -v "^Note" || true
if grep -q "error:" $OUT/javac.log; then echo "!! javac 有错误，终止"; exit 1; fi
if [ ! -f $OUT/classes/com/thinker/photomark/MainActivity.class ]; then echo "编译失败"; exit 1; fi

echo "[4/7] d8"
$BT/d8 --release --min-api 26 --lib $JAR --output $OUT $(find $OUT/classes -name '*.class') >/dev/null

echo "[5/7] 打包 dex"
cd $OUT && cp base.apk unsigned.apk && zip -q -j unsigned.apk classes.dex && cd ..

echo "[6/7] zipalign"
$BT/zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk

echo "[7/7] 签名"
KS=$(cd ..; pwd)/keystore/pm.keystore
mkdir -p $(dirname $KS)
if [ ! -f $KS ]; then
  $KEYTOOL -genkeypair -v -keystore $KS -alias pm -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass photomark -keypass photomark \
    -dname "CN=PhotoMark, OU=Thinker, O=Thinker, L=Chengdu, ST=Sichuan, C=CN" >/dev/null 2>&1
fi
$BT/apksigner sign --ks $KS --ks-pass pass:photomark --key-pass pass:photomark \
  --out PhotoMark-v${VER}.apk $OUT/aligned.apk
$BT/apksigner verify --print-certs PhotoMark-v${VER}.apk | head -4
echo "OK -> $(pwd)/PhotoMark-v${VER}.apk"
ls -lh PhotoMark-v${VER}.apk
