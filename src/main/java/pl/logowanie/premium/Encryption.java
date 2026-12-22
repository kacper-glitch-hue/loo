package pl.logowanie.premium;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToMessageDecoder;
import io.netty.handler.codec.MessageToMessageEncoder;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.util.List;

/** Szyfrowanie AES/CFB8 wpięte w potok Netty, tak jak robi to serwer w online-mode. */
final class Encryption {
    private Encryption() {}

    static void enable(Channel channel, byte[] secret) throws GeneralSecurityException {
        Cipher decrypt = cipher(Cipher.DECRYPT_MODE, secret);
        Cipher encrypt = cipher(Cipher.ENCRYPT_MODE, secret);
        // Wejście: deszyfrowanie przed podziałem na ramki. Wyjście: szyfrowanie po dodaniu długości.
        channel.pipeline().addBefore("splitter", "logowanie-decrypt", new Decoder(decrypt));
        channel.pipeline().addBefore("prepender", "logowanie-encrypt", new Encoder(encrypt));
    }

    private static Cipher cipher(int mode, byte[] secret) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CFB8/NoPadding");
        cipher.init(mode, new SecretKeySpec(secret, "AES"), new IvParameterSpec(secret));
        return cipher;
    }

    private static final class Decoder extends MessageToMessageDecoder<ByteBuf> {
        private final Cipher cipher;

        private Decoder(Cipher cipher) { this.cipher = cipher; }

        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
            byte[] result = cipher.update(ByteBufUtil.getBytes(in));
            if (result != null) out.add(Unpooled.wrappedBuffer(result));
        }
    }

    private static final class Encoder extends MessageToMessageEncoder<ByteBuf> {
        private final Cipher cipher;

        private Encoder(Cipher cipher) { this.cipher = cipher; }

        @Override
        protected void encode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
            byte[] result = cipher.update(ByteBufUtil.getBytes(in));
            out.add(result == null ? Unpooled.EMPTY_BUFFER : Unpooled.wrappedBuffer(result));
        }
    }
}
