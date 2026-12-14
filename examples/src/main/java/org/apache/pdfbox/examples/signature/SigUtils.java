/*
 * Copyright 2017 The Apache Software Foundation.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.pdfbox.examples.signature;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.examples.signature.cert.CertificateVerificationException;
import org.apache.pdfbox.examples.signature.cert.CertificateVerifier;
import org.apache.pdfbox.examples.util.ConnectedInputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.SecurityProvider;
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature;

import org.bouncycastle.asn1.ASN1Object;
import org.bouncycastle.asn1.cms.Attribute;
import org.bouncycastle.asn1.cms.AttributeTable;
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.SignerInformationVerifier;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.tsp.TSPException;
import org.bouncycastle.tsp.TimeStampToken;
import org.bouncycastle.util.Store;
import org.bouncycastle.util.StoreException;

/**
 * Utility class for the signature / timestamp examples.
 * <p>
 * This is example code, not production code. It shows how signing, timestamping and validation
 * can be done, but it isn't hardened for production use. Review it and adjust it to your needs
 * and to your security requirements before using it, e.g. the URL access control in
 * {@link #checkAccess(URI)}, the certificate checks and the timeouts.
 * 
 * @author Tilman Hausherr
 */
public class SigUtils
{
    private static final Log LOG = LogFactory.getLog(SigUtils.class);

    // Certificates / CRLs / LDAP needed for our unit tests; add yours
    // or create your own logic in checkAccess()
    private static final Set<String> ALLOW_URL_SET = new HashSet<>(Arrays.asList(
                 "http://www.pki.admin.ch/aia/RegularCA01.crt",
                   "http://www.pki.admin.ch/aia/RootCAII.crt",
                   "http://www.pki.admin.ch/aia/RootCAIV.crt",
                   "http://www.pki.admin.ch/crl/RegularCA01.crl",
                   "http://www.pki.admin.ch/crl/RootCAII.crl",
                   "http://www.pki.admin.ch/crl/RootCAIV.crl",
                   "http://www.pki.admin.ch/aia/RegulatedCA02.crt",
                   "http://www.pki.admin.ch/aia/ocsp",
                   "http://www.pki.admin.ch/crl/RegulatedCA02.crl",
                   "http://repository.certum.pl/ctnca2.cer",
                   "http://repository.certum.pl/ctnca.cer",
                   "http://subca.repository.certum.pl/ctsca2021.cer",
                   "http://crl.geotrust.com/crls/adobeca1.crl",
                   "http://crl.adobe.com/cds.crl",
                   "http://subca.crl.certum.pl/ctsca2021.crl",
                   "http://subca.ocsp-certum.com",
                   "http://crl.certum.pl/ctnca2.crl",
                   "http://www.freetsa.org/tsa.crt",
                   "http://www.freetsa.org:2560",
                   "http://www.freetsa.org/crl/root_ca.crl",
                   "http://www.gemboxsoftware.com/test/pki/cert/GemBoxCA.crt",
                   "http://www.gemboxsoftware.com/test/pki/cert/GemBoxRSA.crt",
                   "http://www.ca.gov.si/crt/si-trust-root.crt",
                   "ldap://x500.gov.si/cn=SI-TRUST%20Root,oi=VATSI-17659957,o=Republika%20Slovenija,c=SI?certificateRevocationList"));

    // URLs of the local test PKI started by the unit tests, see allowURL()
    private static final Set<String> TEST_URL_SET = ConcurrentHashMap.newKeySet();
    private static final int CONNECT_TIMEOUT_MS = 10_000; 
    private static final int READ_TIMEOUT_MS = 20_000;

    private SigUtils()
    {
    }

    /**
     * Get the access permissions granted for this document in the DocMDP transform parameters
     * dictionary. Details are described in the table "Entries in the DocMDP transform parameters
     * dictionary" in the PDF specification.
     *
     * @param doc document.
     * @return the permission value. 0 means no DocMDP transform parameters dictionary exists. Other
     * return values are 1, 2 or 3. 2 is also returned if the DocMDP transform parameters dictionary
     * is found but did not contain a /P entry, or if the value is outside the valid range.
     */
    public static int getMDPPermission(PDDocument doc)
    {
        COSDictionary permsDict = doc.getDocumentCatalog().getCOSObject()
                .getCOSDictionary(COSName.PERMS);
        if (permsDict == null)
        {
            return 0;
        }
        COSDictionary signatureDict = permsDict.getCOSDictionary(COSName.DOCMDP);
        if (signatureDict == null)
        {
            return 0;
        }
        COSArray refArray = signatureDict.getCOSArray(COSName.REFERENCE);
        if (refArray == null)
        {
            return 0;
        }

        for (int i = 0; i < refArray.size(); ++i)
        {
            COSDictionary transformDict = getDocMdpTransformParams(refArray.getObject(i));
            if (transformDict != null)
            {
                int accessPermissions = transformDict.getInt(COSName.P, 2);
                return accessPermissions < 1 || accessPermissions > 3 ? 2 : accessPermissions;
            }
        }
        return 0;
    }

    /**
     * Returns the transform parameters if the given signature reference entry uses the DocMDP
     * transform method, otherwise null.
     */
    private static COSDictionary getDocMdpTransformParams(COSBase base)
    {
        if (!(base instanceof COSDictionary))
        {
            return null;
        }
        COSDictionary sigRefDict = (COSDictionary) base;
        if (!COSName.DOCMDP.equals(sigRefDict.getDictionaryObject(COSName.TRANSFORM_METHOD)))
        {
            return null;
        }
        COSBase params = sigRefDict.getDictionaryObject(COSName.TRANSFORM_PARAMS);
        return params instanceof COSDictionary ? (COSDictionary) params : null;
    }

    /**
     * Set the "modification detection and prevention" permissions granted for this document in the
     * DocMDP transform parameters dictionary. Details are described in the table "Entries in the
     * DocMDP transform parameters dictionary" in the PDF specification.
     *
     * @param doc The document.
     * @param signature The signature object.
     * @param permissions The permissions value (1, 2 or 3).
     *
     * @throws IOException if an approval signature exists.
     * @throws IllegalArgumentException if the permissions value is invalid.
     */
    public static void setMDPPermission(PDDocument doc, PDSignature signature, int permissions)
            throws IOException
    {
        if (permissions != 1 && permissions != 2 && permissions != 3)
        {
            throw new IllegalArgumentException("The permissions value must be 1, 2 or 3");
        }
        for (PDSignature sig : doc.getSignatureDictionaries())
        {
            // "Approval signatures shall follow the certification signature if one is present"
            // thus we don't care about timestamp signatures
            if (COSName.DOC_TIME_STAMP.equals(sig.getCOSObject().getItem(COSName.TYPE)))
            {
                continue;
            }
            if (sig.getCOSObject().containsKey(COSName.CONTENTS))
            {
                throw new IOException("DocMDP transform method not allowed if an approval signature exists");
            }
        }

        COSDictionary sigDict = signature.getCOSObject();

        // DocMDP specific stuff
        // all values in the signature dictionary shall be direct objects
        COSDictionary transformParameters = new COSDictionary();
        transformParameters.setItem(COSName.TYPE, COSName.TRANSFORM_PARAMS);
        transformParameters.setInt(COSName.P, permissions);
        transformParameters.setName(COSName.V, "1.2");
        transformParameters.setNeedToBeUpdated(true);
        transformParameters.setDirect(true);

        COSDictionary referenceDict = new COSDictionary();
        referenceDict.setItem(COSName.TYPE, COSName.SIG_REF);
        referenceDict.setItem(COSName.TRANSFORM_METHOD, COSName.DOCMDP);
        referenceDict.setItem(COSName.DIGEST_METHOD, COSName.getPDFName("SHA1"));
        referenceDict.setItem(COSName.TRANSFORM_PARAMS, transformParameters);
        referenceDict.setNeedToBeUpdated(true);
        referenceDict.setDirect(true);

        COSArray referenceArray = new COSArray();
        referenceArray.add(referenceDict);
        sigDict.setItem(COSName.REFERENCE, referenceArray);
        referenceArray.setNeedToBeUpdated(true);
        referenceArray.setDirect(true);

        // Catalog
        COSDictionary catalogDict = doc.getDocumentCatalog().getCOSObject();
        COSDictionary permsDict = catalogDict.getCOSDictionary(COSName.PERMS);
        if (permsDict == null)
        {
            permsDict = new COSDictionary();
            catalogDict.setItem(COSName.PERMS, permsDict);
        }
        permsDict.setItem(COSName.DOCMDP, signature);
        catalogDict.setNeedToBeUpdated(true);
        permsDict.setNeedToBeUpdated(true);
    }

    /**
     * Log if the certificate is not valid for signature usage. Doing this
     * anyway results in Adobe Reader failing to validate the PDF.
     *
     * @param x509Certificate 
     * @throws java.security.cert.CertificateParsingException 
     */
    public static void checkCertificateUsage(X509Certificate x509Certificate)
            throws CertificateParsingException
    {
        // Check whether signer certificate is "valid for usage"
        // https://stackoverflow.com/a/52765021/535646
        // https://www.adobe.com/devnet-docs/acrobatetk/tools/DigSig/changes.html#id1
        boolean[] keyUsage = x509Certificate.getKeyUsage();
        if (keyUsage != null && !keyUsage[0] && !keyUsage[1])
        {
            // (unclear what "signTransaction" is)
            // https://tools.ietf.org/html/rfc5280#section-4.2.1.3
            LOG.error("Certificate key usage does not include " +
                    "digitalSignature nor nonRepudiation");
        }
        List<String> extendedKeyUsage = x509Certificate.getExtendedKeyUsage();
        if (extendedKeyUsage != null &&
            !extendedKeyUsage.contains(KeyPurposeId.id_kp_emailProtection.toString()) &&
            !extendedKeyUsage.contains(KeyPurposeId.id_kp_codeSigning.toString()) &&
            !extendedKeyUsage.contains(KeyPurposeId.anyExtendedKeyUsage.toString()) &&
            !extendedKeyUsage.contains("1.2.840.113583.1.1.5") &&
            // not mentioned in Adobe document, but tolerated in practice
            !extendedKeyUsage.contains("1.3.6.1.4.1.311.10.3.12"))
        {
            LOG.error("Certificate extended key usage does not include " +
                    "emailProtection, nor codeSigning, nor anyExtendedKeyUsage, " +
                    "nor 'Adobe Authentic Documents Trust'");
        }
    }

    /**
     * Log if the certificate is not valid for timestamping.
     *
     * @param x509Certificate 
     * @throws java.security.cert.CertificateParsingException 
     */
    public static void checkTimeStampCertificateUsage(X509Certificate x509Certificate)
            throws CertificateParsingException
    {
        List<String> extendedKeyUsage = x509Certificate.getExtendedKeyUsage();
        // https://tools.ietf.org/html/rfc5280#section-4.2.1.12
        if (extendedKeyUsage != null &&
            !extendedKeyUsage.contains(KeyPurposeId.id_kp_timeStamping.toString()))
        {
            LOG.error("Certificate extended key usage does not include timeStamping");
        }
    }

    /**
     * Log if the certificate is not valid for responding.
     *
     * @param x509Certificate 
     * @throws java.security.cert.CertificateParsingException 
     */
    public static void checkResponderCertificateUsage(X509Certificate x509Certificate)
            throws CertificateParsingException
    {
        List<String> extendedKeyUsage = x509Certificate.getExtendedKeyUsage();
        // https://tools.ietf.org/html/rfc5280#section-4.2.1.12
        if (extendedKeyUsage != null &&
            !extendedKeyUsage.contains(KeyPurposeId.id_kp_OCSPSigning.toString()))
        {
            LOG.error("Certificate extended key usage does not include OCSP responding");
        }
    }

    /**
     * Gets the last relevant signature in the document, i.e. the one with the highest offset.
     * 
     * @param document to get its last signature
     * @return last signature or null when none found
     */
    public static PDSignature getLastRelevantSignature(PDDocument document)
    {
        Comparator<PDSignature> comparatorByOffset =
                Comparator.comparingInt(sig -> sig.getByteRange()[1]);

        // we can't use getLastSignatureDictionary() because this will fail (see PDFBOX-3978) 
        // if a signature is assigned to a pre-defined empty signature field that isn't the last.
        // we get the last in time by looking at the offset in the PDF file.
        Optional<PDSignature> optLastSignature =
                document.getSignatureDictionaries().stream().max(comparatorByOffset);
        if (optLastSignature.isPresent())
        {
            PDSignature lastSignature = optLastSignature.get();
            COSBase type = lastSignature.getCOSObject().getItem(COSName.TYPE);
            if (type == null || COSName.SIG.equals(type) || COSName.DOC_TIME_STAMP.equals(type))
            {
                return lastSignature;
            }
            LOG.warn("Signature with unknown type ignored: " + type);
        }
        return null;
    }

    public static TimeStampToken extractTimeStampTokenFromSignerInformation(SignerInformation signerInformation)
            throws CMSException, IOException, TSPException
    {
        AttributeTable unsignedAttributes = signerInformation.getUnsignedAttributes();
        if (unsignedAttributes == null)
        {
            return null;
        }
        // https://stackoverflow.com/questions/1647759/how-to-validate-if-a-signed-jar-contains-a-timestamp
        Attribute attribute = unsignedAttributes.get(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken);
        if (attribute == null)
        {
            return null;
        }
        ASN1Object obj = attribute.getAttrValues().getObjectAt(0).toASN1Primitive();
        CMSSignedData signedTSTData = new CMSSignedData(obj.getEncoded());
        return new TimeStampToken(signedTSTData);
    }

    public static void validateTimestampToken(TimeStampToken timeStampToken)
            throws TSPException, CertificateException, OperatorCreationException, IOException
    {
        // https://stackoverflow.com/questions/42114742/
        X509CertificateHolder tstCertificateHolder = getCertificateHolderFromTimeStampToken(timeStampToken);
        SignerInformationVerifier siv = 
                new JcaSimpleSignerInfoVerifierBuilder().setProvider(SecurityProvider.getProvider()).build(tstCertificateHolder);
        timeStampToken.validate(siv);
    }

    /**
     * Verify the certificate chain up to the root, including OCSP or CRL. However this does not
     * test whether the root certificate is in a trusted list.<br><br>
     * Please post bad PDF files that succeed and good PDF files that fail in
     * <a href="https://issues.apache.org/jira/browse/PDFBOX-3017">PDFBOX-3017</a>.
     *
     * @param certificatesStore
     * @param certFromSignedData
     * @param signDate
     * @throws CertificateVerificationException
     * @throws CertificateException
     */
    public static void verifyCertificateChain(Store<X509CertificateHolder> certificatesStore,
            X509Certificate certFromSignedData, Date signDate)
            throws CertificateVerificationException, CertificateException
    {
        Collection<X509CertificateHolder> certificateHolders = certificatesStore.getMatches(null);
        Set<X509Certificate> additionalCerts = new HashSet<>();
        JcaX509CertificateConverter certificateConverter = new JcaX509CertificateConverter();
        for (X509CertificateHolder certHolder : certificateHolders)
        {
            X509Certificate certificate = certificateConverter.getCertificate(certHolder);
            if (!certificate.equals(certFromSignedData))
            {
                additionalCerts.add(certificate);
            }
        }
        CertificateVerifier.verifyCertificate(certFromSignedData, additionalCerts, true, signDate);
        //TODO check whether the root certificate is in our trusted list.
        // For the EU, get a list here:
        // https://ec.europa.eu/digital-single-market/en/eu-trusted-lists-trust-service-providers
        // ( getRootCertificates() is not helpful because these are SSL certificates)
    }

    /**
     * Get certificate of a TSA. This sends a real timestamp request for an empty input just to get
     * a certificate. That may have side effects such as quota and rate limits.
     *
     * @param tsaUrl URL
     * @return the X.509 certificate.
     *
     * @throws GeneralSecurityException
     * @throws IOException 
     * @throws URISyntaxException 
     */
    public static X509Certificate getTsaCertificate(String tsaUrl)
            throws GeneralSecurityException, IOException, URISyntaxException
    {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        TSAClient tsaClient = new TSAClient(new URI(tsaUrl).toURL(), null, null, digest);
        InputStream emptyStream = new ByteArrayInputStream(new byte[0]);
        TimeStampToken timeStampToken = tsaClient.getTimeStampToken(emptyStream);
        return getCertificateFromTimeStampToken(timeStampToken);
    }

    /**
     * Extract X.509 certificate from a timestamp
     * @param timeStampToken
     * @return the X.509 certificate.
     * @throws CertificateException 
     * @throws IOException 
     */
    public static X509Certificate getCertificateFromTimeStampToken(TimeStampToken timeStampToken)
            throws CertificateException, IOException
    {
        X509CertificateHolder tstCertificateHolder = getCertificateHolderFromTimeStampToken(timeStampToken);
        return new JcaX509CertificateConverter().getCertificate(tstCertificateHolder);
    }

    private static X509CertificateHolder getCertificateHolderFromTimeStampToken(TimeStampToken timeStampToken)
            throws StoreException, IOException
    {
        @SuppressWarnings("unchecked") // TimeStampToken.getSID() is untyped
        Collection<X509CertificateHolder> tstMatches =
                timeStampToken.getCertificates().getMatches(timeStampToken.getSID());
        if (tstMatches.isEmpty())
        {
            throw new IOException("Timestamp token has no certificates");
        }
        return tstMatches.iterator().next();
    }

    /**
     * Look for gaps in the cross reference table and display warnings if any found. See also
     * <a href="https://stackoverflow.com/questions/71267471/">here</a>.
     *
     * @param doc document.
     */
    public static void checkCrossReferenceTable(PDDocument doc)
    {
        TreeSet<COSObjectKey> set = new TreeSet<>(doc.getDocument().getXrefTable().keySet());
        if (set.size() != set.last().getNumber())
        {
            long n = 0;
            for (COSObjectKey key : set)
            {
                ++n;
                while (n < key.getNumber())
                {
                    LOG.warn("Object " + n + " missing, signature verification may fail in " +
                             "Adobe Reader, see https://stackoverflow.com/questions/71267471/");
                    ++n;
                }
            }
        }
    }
    
    /**
     * A simple but very restrictive access control logic.
     * <p>
     * Create your own but use a zero-trust mindset.
     *
     * @param uri
     * @throws IOException
     */
    public static void checkAccess(URI uri) throws IOException
    {
        String url = uri.toString();
        if (!ALLOW_URL_SET.contains(url) && !TEST_URL_SET.contains(url))
        {
            throw new IOException("URL '" + uri + "' not in ALLOW_URL_SET");
        }
    }

    /**
     * Allows access to a URL in {@link #checkAccess(URI)}. This is only for the unit tests, which
     * start a local test PKI (OCSP, CRL, CA issuers and TSA) on a free port, so its URLs can't be
     * in the fixed list. Don't use this to open the access control in your own code.
     *
     * @param url the exact URL to allow.
     */
    static void allowURL(String url)
    {
        TEST_URL_SET.add(url);
    }

    /**
     * Like {@link URL#openStream()} but will follow redirection from http to https.
     *
     * @param urlString http URL string
     * @return
     * @throws IOException 
     * @throws URISyntaxException 
     */
    public static InputStream openURL(String urlString) throws IOException, URISyntaxException
    {
        URI uri = new URI(urlString);
        String scheme = uri.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme))
        {
            throw new IOException(scheme + " scheme not supported");
        }

        checkAccess(uri);

        HttpURLConnection con = openURI(uri);
        try
        {
            int responseCode = con.getResponseCode();
            LOG.info(responseCode + " " + con.getResponseMessage());
            if (isRedirect(responseCode))
            {
                String location = con.getHeaderField("Location");
                if (location != null &&
                    urlString.startsWith("http://") &&
                    location.startsWith("https://") &&
                    urlString.substring(7).equals(location.substring(8)))
                {
                    // redirection from http:// to https://
                    // change this code if you want to be more flexible (but think about security!)
                    LOG.info("redirection to " + location + " followed");
                    con.disconnect();
                    con = openURI(new URI(location));
                }
                else
                {
                    LOG.info("redirection to " + location + " ignored");
                }
            }
            return new ConnectedInputStream(con, con.getInputStream());
        }
        catch (IOException | URISyntaxException ex)
        {
            con.disconnect();
            throw ex;
        }
    }

    private static HttpURLConnection openURI(URI uri) throws IOException
    {
        HttpURLConnection con = (HttpURLConnection) uri.toURL().openConnection();
        con.setConnectTimeout(CONNECT_TIMEOUT_MS);
        con.setReadTimeout(READ_TIMEOUT_MS);
        return con;
    }

    private static boolean isRedirect(int responseCode)
    {
        return responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
               responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
               responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
               responseCode == 307 || responseCode == 308;
    }
}