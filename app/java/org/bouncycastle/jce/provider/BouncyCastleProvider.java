package org.bouncycastle.jce.provider;

import java.security.Provider;

/**
 * 占位实现：jcifs-ng 里写死了 new BouncyCastleProvider()，只为拿一个能做 MD4 的 Provider。
 * 真 BC 会连带 pqc/jcajce 等 4MB 代码，这里只登记 MD4，其余算法不受影响。
 */
public final class BouncyCastleProvider extends Provider {

    public BouncyCastleProvider() {
        super("BC", 1.0d, "PhotoMark MD4 shim");
        put("MessageDigest.MD4", "com.thinker.photomark.Md4");
        put("Mac.AESCMAC", "com.thinker.photomark.AesCmac");
    }
}
