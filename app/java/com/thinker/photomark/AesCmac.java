package com.thinker.photomark;

import org.bouncycastle.crypto.CipherParameters;
import org.bouncycastle.crypto.engines.AESEngine;
import org.bouncycastle.crypto.macs.CMac;
import org.bouncycastle.crypto.params.KeyParameter;

import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.spec.AlgorithmParameterSpec;

import javax.crypto.MacSpi;

/** AES-CMAC（SMB3 签名/加密密钥派生要用），系统与精简 BC 都不提供这个 Mac 名 */
public final class AesCmac extends MacSpi {

    private final CMac cmac = new CMac(new AESEngine());
    private int macLen = 16;

    @Override
    protected int engineGetMacLength() {
        return macLen;
    }

    @Override
    protected void engineInit(Key key, AlgorithmParameterSpec params)
            throws InvalidKeyException, InvalidAlgorithmParameterException {
        if (key == null) throw new InvalidKeyException("key is null");
        byte[] k = key.getEncoded();
        if (k == null || (k.length != 16 && k.length != 24 && k.length != 32)) {
            throw new InvalidKeyException("AES 密钥长度必须是 16 / 24 / 32 字节");
        }
        CipherParameters p = new KeyParameter(k);
        cmac.init(p);
        macLen = cmac.getMacSize();
    }

    @Override
    protected void engineUpdate(byte input) {
        cmac.update(input);
    }

    @Override
    protected void engineUpdate(byte[] input, int offset, int len) {
        cmac.update(input, offset, len);
    }

    @Override
    protected byte[] engineDoFinal() {
        byte[] out = new byte[macLen];
        cmac.doFinal(out, 0);
        return out;
    }

    @Override
    protected void engineReset() {
        cmac.reset();
    }
}
