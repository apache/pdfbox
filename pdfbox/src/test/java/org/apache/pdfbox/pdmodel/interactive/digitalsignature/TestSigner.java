/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.pdfbox.pdmodel.interactive.digitalsignature;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.io.IOUtils;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;

/**
 * Creates detached CMS signatures for tests, with an RSA key and a self-signed certificate that are
 * generated at runtime. The certificate has no OCSP or CRL URLs, so nothing goes online.
 */
class TestSigner implements SignatureInterface
{
    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";

    private final PrivateKey privateKey;
    private final X509Certificate certificate;

    TestSigner() throws GeneralSecurityException, IOException
    {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
        keyPairGenerator.initialize(2048);
        KeyPair keyPair = keyPairGenerator.generateKeyPair();
        privateKey = keyPair.getPrivate();

        X500Name subject = new X500Name("CN=PDFBox Test Signer");
        long now = System.currentTimeMillis();
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(subject,
                BigInteger.valueOf(now), new Date(now - TimeUnit.DAYS.toMillis(1)),
                new Date(now + TimeUnit.DAYS.toMillis(1)), subject, keyPair.getPublic());
        builder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.nonRepudiation));
        try
        {
            ContentSigner contentSigner =
                    new JcaContentSignerBuilder(SIGNATURE_ALGORITHM).build(privateKey);
            certificate = new JcaX509CertificateConverter()
                    .getCertificate(builder.build(contentSigner));
        }
        catch (OperatorCreationException ex)
        {
            throw new GeneralSecurityException(ex);
        }
    }

    X509Certificate getCertificate()
    {
        return certificate;
    }

    @Override
    public byte[] sign(InputStream content) throws IOException
    {
        try
        {
            CMSSignedDataGenerator gen = new CMSSignedDataGenerator();
            ContentSigner contentSigner =
                    new JcaContentSignerBuilder(SIGNATURE_ALGORITHM).build(privateKey);
            gen.addSignerInfoGenerator(new JcaSignerInfoGeneratorBuilder(
                    new JcaDigestCalculatorProviderBuilder().build())
                    .build(contentSigner, certificate));
            gen.addCertificates(new JcaCertStore(Collections.singletonList(certificate)));
            CMSSignedData signedData =
                    gen.generate(new CMSProcessableByteArray(IOUtils.toByteArray(content)), false);
            return signedData.getEncoded("DER");
        }
        catch (GeneralSecurityException ex)
        {
            throw new IOException(ex);
        }
        catch (CMSException ex)
        {
            throw new IOException(ex);
        }
        catch (OperatorCreationException ex)
        {
            throw new IOException(ex);
        }
    }
}
