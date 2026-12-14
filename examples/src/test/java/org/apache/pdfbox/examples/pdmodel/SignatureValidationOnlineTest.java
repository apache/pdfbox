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

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URISyntaxException;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;

import javax.net.ssl.HttpsURLConnection;

import org.apache.pdfbox.examples.signature.CreateEmbeddedTimeStamp;
import org.apache.pdfbox.examples.signature.CreateSignature;
import org.apache.pdfbox.examples.signature.CreateSignedTimeStamp;
import org.apache.pdfbox.examples.signature.SigUtils;
import org.apache.pdfbox.examples.signature.cert.CertificateVerificationException;
import org.apache.pdfbox.examples.signature.validation.AddValidationInformation;
import org.apache.pdfbox.pdmodel.encryption.SecurityProvider;
import org.apache.pdfbox.util.Charsets;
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

import org.junit.Assert;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Interoperability tests of the signature examples with public servers: TSA, OCSP responders, CRL
 * distribution points and CA issuers. They need network access, and their results depend on these
 * servers, so they don't run by default, only in the "pedantic" profile, which also sets the TSA
 * URL. The same functionality is tested offline in {@link TestCreateSignature}.
 */
public class SignatureValidationOnlineTest
{
    private static final String IN_DIR = "src/test/resources/org/apache/pdfbox/examples/signature/";
    private static final String OUT_DIR = "target/test-output/online/";
    private static final String KEYSTORE_PATH = IN_DIR + "keystore.p12";
    private static final String PASSWORD = "123456";

    private static KeyStore keyStore;
    private static Certificate certificate;
    private static String tsa;

    @BeforeClass
    public static void init() throws IOException, GeneralSecurityException
    {
        Security.addProvider(SecurityProvider.getProvider());
        assertLocalTimeIsCorrect();

        keyStore = KeyStore.getInstance("PKCS12");
        InputStream is = new FileInputStream(KEYSTORE_PATH);
        try
        {
            keyStore.load(is, PASSWORD.toCharArray());
        }
        finally
        {
            is.close();
        }
        certificate = keyStore.getCertificateChain(keyStore.aliases().nextElement())[0];
        tsa = System.getProperty("org.apache.pdfbox.examples.pdmodel.tsa");

        new File(OUT_DIR).mkdirs();
    }

    /**
     * Checks whether the local machine has the correct time, using the "Date" header of an HTTPS
     * server. If the time is wrong, other tests may fail with "OCSP answer is too old".
     * <p>
     * The header only has a precision of one second, which is enough for this check. If you need
     * a precise time check in practice, use a time service with millisecond precision, e.g. NTP.
     */
    private static void assertLocalTimeIsCorrect() throws IOException
    {
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss");

        Date localTime = new Date();
        long remoteTime;
        try
        {
            HttpsURLConnection con = (HttpsURLConnection) new URL("https://www.google.com/").openConnection();
            if (con.getResponseCode() != HttpsURLConnection.HTTP_OK)
            {
                System.out.println("Google returns " + con.getResponseCode());
                return;
            }
            // value of the "Date" header, 0 if missing
            remoteTime = con.getDate();
            con.disconnect();
        }
        catch (IOException ex)
        {
            System.out.println("failed to access google: " + ex.getMessage());
            return;
        }
        if (remoteTime == 0)
        {
            System.out.println("Google sent no Date header");
            return;
        }
        System.out.println("Remote time: " + sdf.format(new Date(remoteTime)));
        System.out.println("Local  time: " + sdf.format(localTime));
        // the header has a resolution of one second
        long diff = Math.abs(localTime.getTime() - remoteTime) / 1000;
        Assert.assertTrue("Local time is off by more than " + diff + " seconds", diff < 15);
    }

    private static void assumeTsa()
    {
        Assume.assumeTrue("No TSA URL defined, test skipped", tsa != null && tsa.length() > 0);
    }

    /**
     * Signs a PDF and adds a timestamp from a public TSA to the signature afterwards.
     */
    @Test
    public void testEmbedTimeStampFromPublicTsa()
            throws IOException, CMSException, OperatorCreationException, GeneralSecurityException,
                   TSPException, CertificateVerificationException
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
    public void testSignWithPublicTsa()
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
    public void testCreateSignedTimeStampWithPublicTsa()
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
    public void testGetTsaCertificateFromPublicTsa()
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
     * CRL fallback is tested. The warning "IOException trying OCSP, will try CRL" is expected.
     */
    @Test
    public void testCrlFallbackWhenOcspUnavailable()
            throws IOException, CMSException, CertificateException, TSPException,
            OperatorCreationException, CertificateVerificationException, NoSuchAlgorithmException
    {
        String hexSignature;
        BufferedReader bfr = new BufferedReader(new InputStreamReader(
                new FileInputStream(IN_DIR + "hexsignature.txt"), Charsets.US_ASCII));
        try
        {
            hexSignature = bfr.readLine();
        }
        finally
        {
            bfr.close();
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
        HashSet<X509CertificateHolder> certificateHolderSet = new HashSet<X509CertificateHolder>();
        certificateHolderSet.addAll(certificatesStore.getMatches(null));
        certificateHolderSet.addAll(timeStampToken.getCertificates().getMatches(null));
        SigUtils.verifyCertificateChain(new CollectionStore<X509CertificateHolder>(certificateHolderSet),
                certFromTimeStamp,
                timeStampToken.getTimeStampInfo().getGenTime());
        SigUtils.checkTimeStampCertificateUsage(certFromTimeStamp);

        // compare the hash of the signature with the hash in the timestamp
        byte[] tsMessageImprintDigest = timeStampToken.getTimeStampInfo().getMessageImprintDigest();
        String hashAlgorithm = timeStampToken.getTimeStampInfo().getMessageImprintAlgOID().getId();
        byte[] sigMessageImprintDigest = MessageDigest.getInstance(hashAlgorithm).digest(signerInformation.getSignature());
        Assert.assertArrayEquals(tsMessageImprintDigest, sigMessageImprintDigest);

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
    public void testAddValidationInformationFromPublicServers()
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
