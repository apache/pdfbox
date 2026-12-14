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
package org.apache.pdfbox.examples.signature.cert;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Security;
import java.security.cert.PKIXCertPathBuilderResult;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.examples.signature.TestPki;
import org.apache.pdfbox.pdmodel.encryption.SecurityProvider;

import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

/**
 * Tests {@link CertificateVerifier} against the local {@link TestPki}: chain building with
 * downloaded CA certificates, and revocation checks with OCSP and with CRLs. Each test runs with
 * and without OCSP URL in the certificate.
 */
@RunWith(Parameterized.class)
public class CertificateVerifierTest
{
    private static TestPki pki;

    @Parameterized.Parameter
    public boolean withOcsp;

    @Parameterized.Parameters
    public static Collection<Object[]> withOcspValues()
    {
        return Arrays.asList(new Object[][] { { true }, { false } });
    }

    @BeforeClass
    public static void init() throws IOException, GeneralSecurityException
    {
        Security.addProvider(SecurityProvider.getProvider());
        pki = new TestPki();
    }

    @AfterClass
    public static void close()
    {
        pki.close();
    }

    /**
     * A valid certificate is accepted. The intermediate and root certificates are downloaded
     * through the "CA issuers" URLs, the revocation status is checked with OCSP or, without OCSP
     * URL, with the CRL.
     */
    @Test
    public void testValidCertificateIsAccepted()
            throws IOException, GeneralSecurityException, CertificateVerificationException
    {
        X509Certificate certificate = pki.issueSignerCertificate(withOcsp);

        PKIXCertPathBuilderResult result = CertificateVerifier.verifyCertificate(certificate,
                new HashSet<X509Certificate>(), true, new Date());

        Assert.assertEquals(pki.getRootCertificate(), result.getTrustAnchor().getTrustedCert());
    }

    /**
     * A certificate revoked before the signing date is rejected, both with OCSP and with the CRL.
     */
    @Test
    public void testCertificateRevokedBeforeSigningIsRejected()
            throws IOException, GeneralSecurityException
    {
        X509Certificate certificate = pki.issueSignerCertificate(withOcsp);
        Date signDate = new Date();
        pki.revoke(certificate, new Date(signDate.getTime() - TimeUnit.HOURS.toMillis(1)));
        Set<X509Certificate> additionalCerts = new HashSet<X509Certificate>();
        additionalCerts.add(pki.getIntermediateCertificate());
        additionalCerts.add(pki.getRootCertificate());

        try
        {
            CertificateVerifier.verifyCertificate(certificate, additionalCerts, true, signDate);
            Assert.fail("revoked certificate was accepted");
        }
        catch (CertificateVerificationException ex)
        {
            Assert.assertTrue("unexpected cause: " + ex.getCause(),
                    ex.getCause() instanceof RevokedCertificateException);
        }
    }

    /**
     * A certificate revoked after the signing date is still accepted for that signature, both with
     * OCSP and with the CRL.
     */
    @Test
    public void testCertificateRevokedAfterSigningIsAccepted()
            throws IOException, GeneralSecurityException, CertificateVerificationException
    {
        X509Certificate certificate = pki.issueSignerCertificate(withOcsp);
        Date now = new Date();
        pki.revoke(certificate, now);
        Date signDate = new Date(now.getTime() - TimeUnit.HOURS.toMillis(1));

        PKIXCertPathBuilderResult result = CertificateVerifier.verifyCertificate(certificate,
                new HashSet<X509Certificate>(), true, signDate);

        Assert.assertEquals(pki.getRootCertificate(), result.getTrustAnchor().getTrustedCert());
    }
}
