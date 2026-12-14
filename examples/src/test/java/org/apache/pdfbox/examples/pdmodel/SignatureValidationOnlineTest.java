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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;

import javax.net.ssl.HttpsURLConnection;

import org.apache.commons.net.ntp.NTPUDPClient;
import org.apache.commons.net.ntp.TimeInfo;
import org.apache.pdfbox.examples.signature.CreateEmbeddedTimeStamp;
import org.apache.pdfbox.examples.signature.CreateSignature;
import org.apache.pdfbox.examples.signature.CreateSignedTimeStamp;
import org.apache.pdfbox.examples.signature.SigUtils;
import org.apache.pdfbox.examples.signature.cert.CertificateVerificationException;
import org.apache.pdfbox.examples.signature.validation.AddValidationInformation;
import org.apache.pdfbox.pdmodel.encryption.SecurityProvider;
import org.apache.pdfbox.util.Hex;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.ocsp.OCSPException;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.tsp.TSPException;
import org.bouncycastle.tsp.TimeStampToken;
import org.bouncycastle.util.CollectionStore;
import org.bouncycastle.util.Selector;
import org.bouncycastle.util.Store;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Interoperability tests of the signature examples with public servers: TSA, OCSP responders, CRL
 * distribution points and CA issuers. They need network access, and their results depend on these
 * servers, so they don't run by default, only in the "pedantic" profile, which also sets the TSA
 * URL. The same functionality is tested offline in {@link TestCreateSignature}.
 */
class SignatureValidationOnlineTest
{
    private static final String IN_DIR = "src/test/resources/org/apache/pdfbox/examples/signature/";
    private static final String OUT_DIR = "target/test-output/online/";
    private static final String KEYSTORE_PATH = IN_DIR + "keystore.p12";
    private static final String PASSWORD = "123456";

    private static KeyStore keyStore;
    private static Certificate certificate;
    private static String tsa;

    @BeforeAll
    static void init() throws IOException, GeneralSecurityException, URISyntaxException
    {
        Security.addProvider(SecurityProvider.getProvider());
        assertLocalTimeIsCorrect();

        keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream is = new FileInputStream(KEYSTORE_PATH))
        {
            keyStore.load(is, PASSWORD.toCharArray());
        }
        certificate = keyStore.getCertificateChain(keyStore.aliases().nextElement())[0];
        tsa = System.getProperty("org.apache.pdfbox.examples.pdmodel.tsa");

        new File(OUT_DIR).mkdirs();
    }

    /**
     * Checks whether the local machine has the correct time. If not, other tests may fail with
     * "OCSP answer is too old".
     */
    private static void assertLocalTimeIsCorrect() throws IOException, URISyntaxException
    {
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");

        Date localTime = new Date();

        // https://stackoverflow.com/questions/4442192/
        InetAddress inetAddress = InetAddress.getByName("pool.ntp.org");
        TimeInfo timeInfo;
        long returnTime;
        try (NTPUDPClient timeClient = new NTPUDPClient())
        {
            timeClient.setDefaultTimeout(Duration.ofMillis(5000));
            timeInfo = timeClient.getTime(inetAddress);
            returnTime = timeInfo.getReturnTime();
        }
        catch (SocketTimeoutException ex)
        {
            // Won't work behind a proxy. Nor on our CI :-(
            System.out.println("Socket timeout when trying to get time from NTP server; trying google");

            String dateString;
            try
            {
                HttpsURLConnection con = (HttpsURLConnection) new URI("https://www.google.com/").toURL().openConnection();
                if (con.getResponseCode() != HttpsURLConnection.HTTP_OK)
                {
                    System.out.println("Google returns " + con.getResponseCode());
                    return;
                }
                dateString = con.getHeaderField("Date");
                con.disconnect();
            }
            catch (IOException ioex)
            {
                System.out.println("failed to access google: " + ioex.getMessage());
                return;
            }
            ZonedDateTime zdt = DateTimeFormatter.RFC_1123_DATE_TIME.parse(dateString, ZonedDateTime::from);
            returnTime = Date.from(zdt.toInstant()).getTime();
        }
        System.out.println("Remote time: " + sdf.format(new Date(returnTime)));
        System.out.println("Local  time: " + sdf.format(localTime));
        long diff = Math.abs(localTime.getTime() - returnTime) / 1000;
        assertTrue(diff < 15, "Local time is off by more than " + diff + " seconds");
    }

    private static void assumeTsa()
    {
        Assumptions.assumeTrue(tsa != null && !tsa.isEmpty(), "No TSA URL defined, test skipped");
    }

    /**
     * Signs a PDF and adds a timestamp from a public TSA to the signature afterwards.
     */
    @Test
    void testEmbedTimeStampFromPublicTsa()
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException, URISyntaxException
    {
        assumeTsa();
        File inFile = new File(IN_DIR, "sign_me.pdf");
        File signedFile = new File(OUT_DIR, "signed.pdf");
        File timeStampedFile = new File(OUT_DIR, "signed-late-tsa.pdf");

        CreateSignature signing = new CreateSignature(keyStore, PASSWORD.toCharArray());
        signing.signDetached(inFile, signedFile);
        SignatureTestHelper.checkSignature(inFile, signedFile, certificate, false, null);

        CreateEmbeddedTimeStamp tsaSigning = new CreateEmbeddedTimeStamp(tsa);
        tsaSigning.embedTimeStamp(signedFile, timeStampedFile);
        SignatureTestHelper.checkSignature(signedFile, timeStampedFile, certificate, true, null);
    }

    /**
     * Signs a PDF with a signed timestamp from a public TSA.
     */
    @Test
    void testSignWithPublicTsa()
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException
    {
        assumeTsa();
        File inFile = new File(IN_DIR, "sign_me_tsa.pdf");
        File outFile = new File(OUT_DIR, "signed_tsa.pdf");

        CreateSignature signing = new CreateSignature(keyStore, PASSWORD.toCharArray());
        signing.signDetached(inFile, outFile, tsa);
        SignatureTestHelper.checkSignature(inFile, outFile, certificate, true, null);
    }

    /**
     * Creates a timestamp only signature (ETSI.RFC3161) with a public TSA, and adds validation
     * information from the public OCSP and CRL servers of that TSA.
     */
    @Test
    void testCreateSignedTimeStampWithPublicTsa()
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, OCSPException
    {
        assumeTsa();
        File inFile = new File(IN_DIR, "sign_me.pdf");
        File outFile = new File(OUT_DIR, "timestamped.pdf");
        File ltvFile = new File(OUT_DIR, "timestamped_LTV.pdf");

        CreateSignedTimeStamp signing = new CreateSignedTimeStamp(tsa);
        signing.signDetached(inFile, outFile);

        new AddValidationInformation().validateSignature(outFile, ltvFile);
        SignatureTestHelper.checkLTV(ltvFile);
    }

    /**
     * Gets the certificate of a public TSA with SigUtils.getTsaCertificate().
     */
    @Test
    void testGetTsaCertificateFromPublicTsa()
            throws GeneralSecurityException, IOException, URISyntaxException
    {
        assumeTsa();
        X509Certificate tsaCert = SigUtils.getTsaCertificate(tsa);
        tsaCert.checkValidity();
        SigUtils.checkTimeStampCertificateUsage(tsaCert);
        SigUtils.checkCertificateUsage(tsaCert);
    }

    /**
     * Test getting CRLs when OCSP (adobe-ocsp.geotrust.com) is unavailable.
     * This validates the certificates of the signature from the file 083698.pdf, which is
     * 109TH CONGRESS 2D SESSION H. R. 5500, from MAY 25, 2006.
     * <p>
     * The OCSP URL is deliberately not in SigUtils.ALLOW_URL_SET, so OCSP always fails and the
     * CRL fallback is tested. The warning "Exception trying OCSP, will try CRL" is expected.
     */
    @Test
    void testCrlFallbackWhenOcspUnavailable()
            throws IOException, CMSException, CertificateException, TSPException,
            OperatorCreationException, CertificateVerificationException, NoSuchAlgorithmException
    {
        String hexSignature;
        try (BufferedReader bfr = new BufferedReader(new InputStreamReader(
                new FileInputStream(IN_DIR + "hexsignature.txt"), StandardCharsets.US_ASCII)))
        {
            hexSignature = bfr.readLine();
        }

        CMSSignedData signedData = new CMSSignedData(new ByteArrayInputStream(Hex.decodeHex(hexSignature)));
        Collection<SignerInformation> signers = signedData.getSignerInfos().getSigners();
        SignerInformation signerInformation = signers.iterator().next();
        Store<X509CertificateHolder> certificatesStore = signedData.getCertificates();
        @SuppressWarnings("unchecked") // SignerInformation.getSID() is untyped
        Collection<X509CertificateHolder> matches = certificatesStore.getMatches(signerInformation.getSID());
        X509CertificateHolder certificateHolder = matches.iterator().next();
        X509Certificate certFromSignedData = new JcaX509CertificateConverter().getCertificate(certificateHolder);
        SigUtils.checkCertificateUsage(certFromSignedData);

        TimeStampToken timeStampToken = SigUtils.extractTimeStampTokenFromSignerInformation(signerInformation);
        SigUtils.validateTimestampToken(timeStampToken);
        @SuppressWarnings("unchecked") // TimeStampToken.getSID() is untyped
        Collection<X509CertificateHolder> tstMatches =
            timeStampToken.getCertificates().getMatches((Selector<X509CertificateHolder>) timeStampToken.getSID());
        X509CertificateHolder tstCertHolder = tstMatches.iterator().next();
        X509Certificate certFromTimeStamp = new JcaX509CertificateConverter().getCertificate(tstCertHolder);
        // merge both stores using a set to remove duplicates
        HashSet<X509CertificateHolder> certificateHolderSet = new HashSet<>();
        certificateHolderSet.addAll(certificatesStore.getMatches(null));
        certificateHolderSet.addAll(timeStampToken.getCertificates().getMatches(null));
        SigUtils.verifyCertificateChain(new CollectionStore<>(certificateHolderSet),
                certFromTimeStamp,
                timeStampToken.getTimeStampInfo().getGenTime());
        SigUtils.checkTimeStampCertificateUsage(certFromTimeStamp);

        // compare the hash of the signature with the hash in the timestamp
        byte[] tsMessageImprintDigest = timeStampToken.getTimeStampInfo().getMessageImprintDigest();
        String hashAlgorithm = timeStampToken.getTimeStampInfo().getMessageImprintAlgOID().getId();
        byte[] sigMessageImprintDigest = MessageDigest.getInstance(hashAlgorithm).digest(signerInformation.getSignature());
        assertArrayEquals(tsMessageImprintDigest, sigMessageImprintDigest);

        certFromSignedData.checkValidity(timeStampToken.getTimeStampInfo().getGenTime());
        SigUtils.verifyCertificateChain(certificatesStore, certFromSignedData, timeStampToken.getTimeStampInfo().getGenTime());
    }

    /**
     * Test adding LTV information with public servers. This tests the status quo. If we use a new
     * file (or if the file gets updated) then the test may have to be adjusted. The test is not
     * really perfect, but it tries to check a minimum of things that should match. If the test
     * fails and you didn't change anything in signing, then find out whether some external servers
     * involved are unresponsive. At the time of writing this, the OCSP server
     * http://ocsp.quovadisglobal.com responds with 502 "UNAUTHORIZED". That is not a problem as
     * long as the CRL URL works.
     */
    @Test
    void testAddValidationInformationFromPublicServers()
            throws IOException, GeneralSecurityException, OCSPException, OperatorCreationException, CMSException
    {
        File inFile = new File("target/pdfs", "notCertified_368835_Sig_en_201026090509.pdf");
        String name = inFile.getName();
        String substring = name.substring(0, name.lastIndexOf('.'));

        File outFile = new File(OUT_DIR, substring + "_LTV.pdf");
        AddValidationInformation addValidationInformation = new AddValidationInformation();
        addValidationInformation.validateSignature(inFile, outFile);

        SignatureTestHelper.checkLTV(outFile);
    }
}
