package ua.obs.userprofile;

import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Date;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

final class TlsTestMaterial {
    record Leaf(Path certificate, Path key) { }
    final Path directory;
    final Path caCertificate;
    final KeyPair caKey;
    final X500Name issuer = new X500Name("CN=OBS test-only CA");
    final Leaf authorized;
    final Leaf denied;

    TlsTestMaterial() throws Exception {
        directory = Files.createTempDirectory("obs-profile-test-tls-");
        caKey = keyPair();
        caCertificate = directory.resolve("ca.crt");
        var builder = builder(issuer, caKey, issuer);
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign));
        write(caCertificate, sign(builder));
        authorized = leaf("spiffe://obs.test/customer-provisioning", "authorized");
        denied = leaf("spiffe://obs.test/unauthorized", "denied");
    }

    private Leaf leaf(String identity, String name) throws Exception {
        var pair = keyPair();
        var builder = builder(new X500Name("CN=" + name), pair, issuer);
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
        builder.addExtension(Extension.extendedKeyUsage, false,
                new ExtendedKeyUsage(new KeyPurposeId[] {KeyPurposeId.id_kp_serverAuth, KeyPurposeId.id_kp_clientAuth}));
        builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName[] {
                new GeneralName(GeneralName.dNSName, "localhost"),
                new GeneralName(GeneralName.uniformResourceIdentifier, identity)}));
        Path certificate = directory.resolve(name + ".crt");
        Path key = directory.resolve(name + ".key");
        write(certificate, sign(builder));
        write(key, new org.bouncycastle.util.io.pem.PemObject("PRIVATE KEY", pair.getPrivate().getEncoded()));
        return new Leaf(certificate, key);
    }

    private X509CertificateHolder sign(JcaX509v3CertificateBuilder builder) throws Exception {
        return builder.build(new JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(new BouncyCastleProvider()).build(caKey.getPrivate()));
    }

    private static JcaX509v3CertificateBuilder builder(X500Name subject, KeyPair pair, X500Name issuer) {
        Instant now = Instant.now();
        return new JcaX509v3CertificateBuilder(issuer, new BigInteger(120, new SecureRandom()),
                Date.from(now.minusSeconds(60)), Date.from(now.plusSeconds(3600)), subject, pair.getPublic());
    }

    private static KeyPair keyPair() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static void write(Path path, Object object) throws Exception {
        try (var writer = new JcaPEMWriter(Files.newBufferedWriter(path))) {
            writer.writeObject(object);
        }
    }
}
