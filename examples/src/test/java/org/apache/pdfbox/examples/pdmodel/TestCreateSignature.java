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
package org.apache.pdfbox.examples.pdmodel;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.geom.Rectangle2D;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.Collection;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.examples.signature.CreateEmbeddedTimeStamp;
import org.apache.pdfbox.examples.signature.CreateSignature;
import org.apache.pdfbox.examples.signature.CreateSignedTimeStamp;
import org.apache.pdfbox.examples.signature.CreateVisibleSignature;
import org.apache.pdfbox.examples.signature.CreateVisibleSignature2;
import org.apache.pdfbox.examples.signature.SigUtils;
import org.apache.pdfbox.examples.signature.TestPki;
import org.apache.pdfbox.examples.signature.cert.CertificateVerificationException;
import org.apache.pdfbox.examples.signature.validation.AddValidationInformation;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.SecurityProvider;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;

import org.bouncycastle.cert.ocsp.OCSPException;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.tsp.TSPException;
import org.bouncycastle.tsp.TSPValidationException;
import org.bouncycastle.tsp.TimeStampToken;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Test for the signature examples. Each test case will run twice: once with SignatureInterface
 * and once using external signature creation scenario.
 * <p>
 * The tests use a local test PKI ({@link TestPki}) for the certificates, OCSP, CRLs and
 * timestamps, so they don't need network access. Tests against public servers are in
 * {@link SignatureValidationOnlineTest}.
 */
class TestCreateSignature
{
    private static final String IN_DIR = "src/test/resources/org/apache/pdfbox/examples/signature/";
    private static final String OUT_DIR = "target/test-output/";
    private static final String JPEG_PATH = IN_DIR + "stamp.jpg";
    private static final String PASSWORD = "123456";

    private static TestPki pki;
    private static KeyStore keyStore = null;
    private static Certificate certificate;
    private static String tsa;

    /**
     * Values for {@link #externallySign} test parameter to specify if signing should be conducted
     * using externally signing scenario ({@code true}) or SignatureInterface ({@code false}).
     */

    private static Collection<Boolean> signingTypes()
    {
        return Arrays.asList(false, true);
    }

    @BeforeAll
    static void init() throws IOException, GeneralSecurityException
    {
        Security.addProvider(SecurityProvider.getProvider());

        pki = new TestPki();
        keyStore = pki.createSignerKeyStore(PASSWORD.toCharArray(), true);
        certificate = keyStore.getCertificateChain(keyStore.aliases().nextElement())[0];
        // to test with an external TSA, assign its URL here; checks that only work with the
        // local TSA are skipped then, see isLocalTsa()
        tsa = pki.getTsaUrl();

        new File("target/test-output").mkdirs();
    }

    @AfterAll
    static void close()
    {
        pki.close();
    }

    /**
     * Signs a PDF using the "adbe.pkcs7.detached" SubFilter with the SHA-256 digest, and adds a
     * timestamp to the signature afterwards.
     *
     * @throws IOException
     * @throws GeneralSecurityException
     * @throws CMSException
     * @throws OperatorCreationException
     * @throws TSPException
     * @throws CertificateVerificationException
     * @throws URISyntaxException
     */
    @ParameterizedTest
    @MethodSource("signingTypes")
    void testDetachedSHA256(boolean externallySign)
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException, URISyntaxException
    {
        // sign PDF
        CreateSignature signing = new CreateSignature(keyStore, PASSWORD.toCharArray());
        signing.setExternalSigning(externallySign);

        final String fileName = getOutputFileName("signed{0}.pdf", externallySign);
        final String fileName2 = getOutputFileName("signed{0}-late-tsa.pdf", externallySign);
        signing.signDetached(new File(IN_DIR + "sign_me.pdf"), new File(OUT_DIR + fileName));

        checkSignature(new File(IN_DIR, "sign_me.pdf"), new File(OUT_DIR, fileName), false);

        CreateEmbeddedTimeStamp tsaSigning = new CreateEmbeddedTimeStamp(tsa);
        tsaSigning.embedTimeStamp(new File(OUT_DIR, fileName), new File(OUT_DIR, fileName2));
        checkSignature(new File(OUT_DIR, fileName), new File(OUT_DIR, fileName2), true);
    }

    /**
     * Signs a PDF using the "adbe.pkcs7.detached" SubFilter with the SHA-256 digest and a signed
     * timestamp from a Time Stamping Authority (TSA) server. A response with a nonce that doesn't
     * match the request must be rejected.
     *
     * @throws IOException
     * @throws GeneralSecurityException
     * @throws CMSException
     * @throws OperatorCreationException
     * @throws TSPException
     * @throws CertificateVerificationException
     */
    @ParameterizedTest
    @MethodSource("signingTypes")
    void testDetachedSHA256WithTSA(boolean externallySign)
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException
    {
        String inPath = IN_DIR + "sign_me_tsa.pdf";
        String outPath = OUT_DIR + getOutputFileName("signed{0}_tsa.pdf", externallySign);

        if (isLocalTsa())
        {
            // sign PDF (will fail due to the nonce differing)
            CreateSignature signing1 = new CreateSignature(keyStore, PASSWORD.toCharArray());
            signing1.setExternalSigning(externallySign);
            pki.setTsaNonceMismatch(true);
            try
            {
                IOException ex = assertThrows(IOException.class,
                        () -> signing1.signDetached(new File(inPath), new File(outPath), tsa));
                assertInstanceOf(TSPValidationException.class, ex.getCause());
            }
            finally
            {
                pki.setTsaNonceMismatch(false);
            }
            new File(outPath).delete();
        }

        CreateSignature signing2 = new CreateSignature(keyStore, PASSWORD.toCharArray());
        signing2.setExternalSigning(externallySign);
        signing2.signDetached(new File(inPath), new File(outPath), tsa);
        checkSignature(new File(inPath), new File(outPath), true);
    }

    /**
     * Test timestamp only signature (ETSI.RFC3161), and adding validation information for it.
     *
     * @throws IOException
     * @throws CMSException
     * @throws OperatorCreationException
     * @throws GeneralSecurityException
     * @throws TSPException
     * @throws CertificateVerificationException
     */
    @Test
    void testCreateSignedTimeStamp()
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException, OCSPException
    {
        final String fileName = "timestamped.pdf";
        CreateSignedTimeStamp signing = new CreateSignedTimeStamp(tsa);
        signing.signDetached(new File(IN_DIR + "sign_me.pdf"), new File(OUT_DIR + fileName));

        try (PDDocument doc = Loader.loadPDF(new File(OUT_DIR + fileName)))
        {
            PDSignature signature = doc.getLastSignatureDictionary();
            byte[] totalFileContent = Files.readAllBytes(new File(OUT_DIR, fileName).toPath());
            byte[] signedFileContent = signature.getSignedContent(totalFileContent);
            byte[] contents = signature.getContents();
            ByteArrayInputStream certStream = new ByteArrayInputStream(contents);
            TimeStampToken timeStampToken = new TimeStampToken(new CMSSignedData(certStream));
            certStream.reset();
            Collection<? extends Certificate> certs =
                    CertificateFactory.getInstance("X.509").generateCertificates(certStream);

            String hashAlgorithm = timeStampToken.getTimeStampInfo().getMessageImprintAlgOID().getId();
            // compare the hash of the signed content with the hash in the timestamp
            assertArrayEquals(MessageDigest.getInstance(hashAlgorithm).digest(signedFileContent),
                    timeStampToken.getTimeStampInfo().getMessageImprintDigest());

            X509Certificate certFromTimeStamp = (X509Certificate) certs.iterator().next();
            SigUtils.checkTimeStampCertificateUsage(certFromTimeStamp);
            SigUtils.validateTimestampToken(timeStampToken);
            SigUtils.verifyCertificateChain(timeStampToken.getCertificates(),
                    certFromTimeStamp,
                    timeStampToken.getTimeStampInfo().getGenTime());
        }

        File inFile = new File(OUT_DIR, fileName);
        String name = inFile.getName();
        String substring = name.substring(0, name.lastIndexOf('.'));

        File outFile = new File(OUT_DIR, substring + "_LTV.pdf");
        // use main() for extra coverage, only possible if in the same directory
        AddValidationInformation.main(new String[] { inFile.getAbsolutePath() });

        checkLTVWithRevocationInformation(outFile);
    }

    /**
     * Test adding validation information (DSS / VRI) to a signature with a timestamp. The
     * revocation information of the signing certificate and of the TSA certificate is fetched with
     * OCSP, the one of the intermediate CA certificate with a CRL.
     *
     * @throws IOException
     * @throws GeneralSecurityException
     * @throws OCSPException
     * @throws OperatorCreationException
     * @throws CMSException
     */
    @Test
    void testAddValidationInformation()
            throws IOException, GeneralSecurityException, OCSPException, OperatorCreationException,
            CMSException
    {
        File inFile = new File(OUT_DIR, "signed_tsa_for_LTV.pdf");
        CreateSignature signing = new CreateSignature(keyStore, PASSWORD.toCharArray());
        signing.signDetached(new File(IN_DIR + "sign_me.pdf"), inFile, tsa);

        File outFile = new File(OUT_DIR, "signed_tsa_for_LTV_LTV.pdf");
        AddValidationInformation addValidationInformation = new AddValidationInformation();
        addValidationInformation.validateSignature(inFile, outFile);

        checkLTVWithRevocationInformation(outFile);
    }

    /**
     * PDFBOX-6423: adding validation information to a signature with a timestamp whose TSA
     * certificate can only be checked with a CRL. That CRL must get a VRI entry like an OCSP
     * response.
     *
     * @throws IOException
     * @throws GeneralSecurityException
     * @throws OCSPException
     * @throws OperatorCreationException
     * @throws CMSException
     */
    @Test
    void testAddValidationInformationWithTsaCheckedByCrl()
            throws IOException, GeneralSecurityException, OCSPException, OperatorCreationException,
            CMSException
    {
        File inFile = new File(OUT_DIR, "signed_tsa_crl_for_LTV.pdf");
        CreateSignature signing = new CreateSignature(keyStore, PASSWORD.toCharArray());
        pki.setTsaCrlOnly(true);
        try
        {
            signing.signDetached(new File(IN_DIR + "sign_me.pdf"), inFile, tsa);
        }
        finally
        {
            pki.setTsaCrlOnly(false);
        }

        File outFile = new File(OUT_DIR, "signed_tsa_crl_for_LTV_LTV.pdf");
        AddValidationInformation addValidationInformation = new AddValidationInformation();
        addValidationInformation.validateSignature(inFile, outFile);

        checkLTVWithRevocationInformation(outFile);
    }

    /**
     * PDFBOX-6423: adding validation information when the signature doesn't contain the root CA
     * certificate, so that it must be downloaded through the CA issuers URL of an issuer while the
     * chain is processed. This failed with a ConcurrentModificationException.
     *
     * @throws IOException
     * @throws GeneralSecurityException
     * @throws OCSPException
     * @throws OperatorCreationException
     * @throws CMSException
     */
    @Test
    void testAddValidationInformationDownloadsMissingRootCertificate()
            throws IOException, GeneralSecurityException, OCSPException, OperatorCreationException,
            CMSException
    {
        KeyStore subCaKeyStore = pki.createSubCaSignerKeyStore(PASSWORD.toCharArray());
        File inFile = new File(OUT_DIR, "signed_subca_for_LTV.pdf");
        CreateSignature signing = new CreateSignature(subCaKeyStore, PASSWORD.toCharArray());
        signing.signDetached(new File(IN_DIR + "sign_me.pdf"), inFile);

        File outFile = new File(OUT_DIR, "signed_subca_for_LTV_LTV.pdf");
        AddValidationInformation addValidationInformation = new AddValidationInformation();
        addValidationInformation.validateSignature(inFile, outFile);

        SignatureTestHelper.checkLTV(outFile);
    }

    /**
     * Test creating visual signature.
     *
     * @throws IOException
     * @throws CMSException
     * @throws OperatorCreationException
     * @throws GeneralSecurityException
     * @throws TSPException
     * @throws CertificateVerificationException
     */
    @ParameterizedTest
    @MethodSource("signingTypes")
    void testCreateVisibleSignature(boolean externallySign)
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException
    {
        // sign PDF
        String inPath = IN_DIR + "sign_me_visible.pdf";
        File destFile;
        try (FileInputStream fis = new FileInputStream(JPEG_PATH))
        {
            CreateVisibleSignature signing = new CreateVisibleSignature(keyStore, PASSWORD.toCharArray());
            signing.setVisibleSignDesigner(inPath, 0, 0, -50, fis, 1);
            signing.setVisibleSignatureProperties("name", "location", "Security", 0, 1, true);
            signing.setExternalSigning(externallySign);
            destFile = new File(OUT_DIR + getOutputFileName("signed{0}_visible.pdf", externallySign));
            signing.signPDF(new File(inPath), destFile, null);
        }

        checkSignature(new File(inPath), destFile, false);
    }

    /**
     * Test creating visual signature with the modernized example.
     *
     * @throws IOException
     * @throws CMSException
     * @throws OperatorCreationException
     * @throws GeneralSecurityException
     * @throws TSPException
     * @throws CertificateVerificationException
     */
    @ParameterizedTest
    @MethodSource("signingTypes")
    void testCreateVisibleSignature2(boolean externallySign)
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException
    {
        // sign PDF
        String inPath = IN_DIR + "sign_me_visible.pdf";
        File destFile;

        CreateVisibleSignature2 signing = new CreateVisibleSignature2(keyStore, PASSWORD.toCharArray());
        Rectangle2D humanRect = new Rectangle2D.Float(100, 200, 150, 50);
        signing.setImageFile(new File(JPEG_PATH));
        signing.setExternalSigning(externallySign);
        destFile = new File(OUT_DIR + getOutputFileName("signed{0}_visible2.pdf", externallySign));
        signing.signPDF(new File(inPath), destFile, humanRect, null);

        checkSignature(new File(inPath), destFile, false);
    }

    /**
     * Test SigUtils.getTsaCertificate() by getting the certificate of a TSA.
     *
     * @throws GeneralSecurityException
     * @throws IOException
     * @throws URISyntaxException
     */
    @Test
    void testGetTsaCertificate() throws GeneralSecurityException, IOException, URISyntaxException
    {
        X509Certificate tsaCert = SigUtils.getTsaCertificate(tsa);
        if (isLocalTsa())
        {
            assertEquals(pki.getTsaCertificate(), tsaCert);
        }
        tsaCert.checkValidity();
        SigUtils.checkTimeStampCertificateUsage(tsaCert);
        SigUtils.checkCertificateUsage(tsaCert);
    }

    /**
     * Checks whether the tests use the TSA of the local test PKI. Some checks need to control the
     * TSA, e.g. to send a wrong nonce, and are skipped with an external TSA.
     *
     * @return true if the local TSA is used
     */
    private static boolean isLocalTsa()
    {
        return pki.getTsaUrl().equals(tsa);
    }

    private String getOutputFileName(String filePattern, boolean externallySign)
    {
        return MessageFormat.format(filePattern, (externallySign ? "_ext" : ""));
    }

    private void checkSignature(File origFile, File signedFile, boolean checkTimeStamp)
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
            TSPException, CertificateVerificationException
    {
        SignatureTestHelper.checkSignature(origFile, signedFile, certificate, checkTimeStamp, null);
    }

    /**
     * Like {@link SignatureTestHelper#checkLTV(File)}, and also checks that both OCSP responses
     * and CRLs were added, because the test PKI provides both.
     */
    private static void checkLTVWithRevocationInformation(File outFile)
            throws IOException, GeneralSecurityException, OCSPException, OperatorCreationException,
            CMSException
    {
        SignatureTestHelper.checkLTV(outFile);
        try (PDDocument doc = Loader.loadPDF(outFile))
        {
            COSDictionary dssDict = doc.getDocumentCatalog().getCOSObject().getCOSDictionary(COSName.DSS);
            assertFalse(dssDict.getCOSArray(COSName.getPDFName("OCSPs")).isEmpty(), "no OCSP responses");
            assertFalse(dssDict.getCOSArray(COSName.getPDFName("CRLs")).isEmpty(), "no CRLs");
        }
    }
}
