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
package org.apache.pdfbox.examples.signature;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.pdfbox.io.IOUtils;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERNull;
import org.bouncycastle.asn1.ocsp.OCSPObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.AccessDescription;
import org.bouncycastle.asn1.x509.AuthorityInformationAccess;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.CRLDistPoint;
import org.bouncycastle.asn1.x509.CRLNumber;
import org.bouncycastle.asn1.x509.CRLReason;
import org.bouncycastle.asn1.x509.DistributionPoint;
import org.bouncycastle.asn1.x509.DistributionPointName;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.Extensions;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.X509v2CRLBuilder;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v2CRLBuilder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cert.ocsp.BasicOCSPResp;
import org.bouncycastle.cert.ocsp.BasicOCSPRespBuilder;
import org.bouncycastle.cert.ocsp.CertificateID;
import org.bouncycastle.cert.ocsp.CertificateStatus;
import org.bouncycastle.cert.ocsp.OCSPReq;
import org.bouncycastle.cert.ocsp.OCSPRespBuilder;
import org.bouncycastle.cert.ocsp.Req;
import org.bouncycastle.cert.ocsp.RespID;
import org.bouncycastle.cert.ocsp.RevokedStatus;
import org.bouncycastle.cert.ocsp.UnknownStatus;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.DefaultDigestAlgorithmIdentifierFinder;
import org.bouncycastle.operator.DigestCalculatorProvider;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.bouncycastle.tsp.TSPAlgorithms;
import org.bouncycastle.tsp.TimeStampRequest;
import org.bouncycastle.tsp.TimeStampRequestGenerator;
import org.bouncycastle.tsp.TimeStampResponseGenerator;
import org.bouncycastle.tsp.TimeStampTokenGenerator;

/**
 * A local test PKI for the signature examples, so that their tests don't need public servers.
 * <p>
 * It generates a root CA, an intermediate CA, a TSA certificate and an OCSP responder certificate,
 * and starts an HTTP server on a free loopback port that serves
 * <ul>
 * <li>the CA certificates (Authority Information Access "CA issuers"),</li>
 * <li>CRLs of both CAs, generated for each request so that they are fresh,</li>
 * <li>OCSP responses for certificates of the intermediate CA, with the nonce of the request,</li>
 * <li>RFC 3161 timestamps.</li>
 * </ul>
 * Certificates issued by the intermediate CA have an OCSP URL and a CRL distribution point. The
 * intermediate CA certificate only has a CRL distribution point, so both ways of revocation
 * checking are used when validating a chain. The URLs are registered with
 * {@link SigUtils#allowURL(String)}.
 * <p>
 * A sub CA below the intermediate CA issues signing certificates for a longer chain, see
 * {@link #createSubCaSignerKeyStore(char[])}.
 * <p>
 * This is test code with minimal checks, never use it as a real CA.
 * <p>
 * Written for PDFBox; uses the BouncyCastle APIs as in their documentation and tests.
 */
public final class TestPki implements Closeable
{
    private static final Log LOG = LogFactory.getLog(TestPki.class);

    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";
    private static final long VALIDITY_MS = TimeUnit.DAYS.toMillis(1);
    private static final long RESPONSE_VALIDITY_MS = TimeUnit.HOURS.toMillis(1);
    private static final ASN1ObjectIdentifier TSA_POLICY = new ASN1ObjectIdentifier("1.2.3.4.1");

    private static final String ROOT_CRT = "/root.crt";
    private static final String ROOT_CRL = "/root.crl";
    private static final String INTERMEDIATE_CRT = "/intermediate.crt";
    private static final String INTERMEDIATE_CRL = "/intermediate.crl";
    private static final String SUB_CA_CRL = "/subca.crl";
    private static final String OCSP = "/ocsp";
    private static final String TSA = "/tsa";

    private final AtomicLong serialNumber = new AtomicLong(System.currentTimeMillis());
    private final Map<BigInteger, Date> revocations = new ConcurrentHashMap<BigInteger, Date>();
    private final JcaX509ExtensionUtils extensionUtils;
    private final DigestCalculatorProvider digestCalculatorProvider;
    private final HttpServer server;
    private final String baseUrl;

    private final KeyPair rootKeyPair;
    private final X509Certificate rootCertificate;
    private final KeyPair intermediateKeyPair;
    private final X509Certificate intermediateCertificate;
    private final KeyPair ocspKeyPair;
    private final X509Certificate ocspCertificate;
    private final KeyPair tsaKeyPair;
    private final X509Certificate tsaCertificate;
    private final X509Certificate tsaCrlOnlyCertificate;
    private final KeyPair subCaKeyPair;
    private final X509Certificate subCaCertificate;

    private volatile boolean tsaNonceMismatch;
    private volatile boolean tsaCrlOnly;

    /**
     * Generates the CA, OCSP and TSA keys and certificates and starts the server.
     *
     * @throws IOException if the server can't be started.
     * @throws GeneralSecurityException if the keys or certificates can't be created.
     */
    public TestPki() throws IOException, GeneralSecurityException
    {
        extensionUtils = new JcaX509ExtensionUtils();
        try
        {
            digestCalculatorProvider = new JcaDigestCalculatorProviderBuilder().build();
        }
        catch (OperatorCreationException ex)
        {
            throw new GeneralSecurityException(ex);
        }

        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        server = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
        baseUrl = "http://" + loopback.getHostAddress() + ":" + server.getAddress().getPort();

        rootKeyPair = generateKeyPair();
        X500Name rootName = new X500Name("CN=PDFBox Test Root CA");
        X509v3CertificateBuilder rootBuilder =
                createBuilder(rootName, rootName, rootKeyPair.getPublic());
        rootBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        rootBuilder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        rootBuilder.addExtension(Extension.subjectKeyIdentifier, false,
                extensionUtils.createSubjectKeyIdentifier(rootKeyPair.getPublic()));
        rootCertificate = sign(rootBuilder, rootKeyPair.getPrivate());

        intermediateKeyPair = generateKeyPair();
        X509v3CertificateBuilder intermediateBuilder = createBuilder(rootName,
                new X500Name("CN=PDFBox Test Intermediate CA"), intermediateKeyPair.getPublic());
        // path length 1 for the sub CA
        intermediateBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(1));
        intermediateBuilder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        addKeyIdentifiers(intermediateBuilder, intermediateKeyPair.getPublic(), rootCertificate);
        intermediateBuilder.addExtension(Extension.authorityInfoAccess, false,
                new AuthorityInformationAccess(new AccessDescription(
                        AccessDescription.id_ad_caIssuers, uri(ROOT_CRT))));
        intermediateBuilder.addExtension(Extension.cRLDistributionPoints, false,
                crlDistributionPoint(ROOT_CRL));
        intermediateCertificate = sign(intermediateBuilder, rootKeyPair.getPrivate());

        ocspKeyPair = generateKeyPair();
        X509v3CertificateBuilder ocspBuilder = createIssuedBuilder("CN=PDFBox Test OCSP Responder",
                ocspKeyPair.getPublic());
        ocspBuilder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
        ocspBuilder.addExtension(Extension.extendedKeyUsage, true,
                new ExtendedKeyUsage(KeyPurposeId.id_kp_OCSPSigning));
        // RFC 6960, 4.2.2.2.1: no revocation check of the responder certificate
        ocspBuilder.addExtension(OCSPObjectIdentifiers.id_pkix_ocsp_nocheck, false, DERNull.INSTANCE);
        ocspCertificate = sign(ocspBuilder, intermediateKeyPair.getPrivate());

        tsaKeyPair = generateKeyPair();
        X509v3CertificateBuilder tsaBuilder = createIssuedBuilder("CN=PDFBox Test TSA",
                tsaKeyPair.getPublic());
        tsaBuilder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
        // RFC 3161, 2.3: the only extended key usage, and critical
        tsaBuilder.addExtension(Extension.extendedKeyUsage, true,
                new ExtendedKeyUsage(KeyPurposeId.id_kp_timeStamping));
        addRevocationInformation(tsaBuilder, true);
        tsaCertificate = sign(tsaBuilder, intermediateKeyPair.getPrivate());

        // same key, but without OCSP URL, so that it must be checked with the CRL
        X509v3CertificateBuilder tsaCrlOnlyBuilder =
                createIssuedBuilder("CN=PDFBox Test TSA CRL only", tsaKeyPair.getPublic());
        tsaCrlOnlyBuilder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.digitalSignature));
        tsaCrlOnlyBuilder.addExtension(Extension.extendedKeyUsage, true,
                new ExtendedKeyUsage(KeyPurposeId.id_kp_timeStamping));
        addRevocationInformation(tsaCrlOnlyBuilder, false);
        tsaCrlOnlyCertificate = sign(tsaCrlOnlyBuilder, intermediateKeyPair.getPrivate());

        subCaKeyPair = generateKeyPair();
        X509v3CertificateBuilder subCaBuilder = createIssuedBuilder("CN=PDFBox Test Sub CA",
                subCaKeyPair.getPublic());
        subCaBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(0));
        subCaBuilder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        // OCSP, but no CA issuers URL
        subCaBuilder.addExtension(Extension.authorityInfoAccess, false,
                new AuthorityInformationAccess(new AccessDescription(
                        AccessDescription.id_ad_ocsp, uri(OCSP))));
        subCaBuilder.addExtension(Extension.cRLDistributionPoints, false,
                crlDistributionPoint(INTERMEDIATE_CRL));
        subCaCertificate = sign(subCaBuilder, intermediateKeyPair.getPrivate());

        server.createContext(ROOT_CRT, new Handler("application/pkix-cert")
        {
            @Override
            byte[] create(byte[] request) throws Exception
            {
                return rootCertificate.getEncoded();
            }
        });
        server.createContext(INTERMEDIATE_CRT, new Handler("application/pkix-cert")
        {
            @Override
            byte[] create(byte[] request) throws Exception
            {
                return intermediateCertificate.getEncoded();
            }
        });
        server.createContext(ROOT_CRL, new Handler("application/pkix-crl")
        {
            @Override
            byte[] create(byte[] request) throws Exception
            {
                return createCrl(rootCertificate, rootKeyPair.getPrivate());
            }
        });
        server.createContext(INTERMEDIATE_CRL, new Handler("application/pkix-crl")
        {
            @Override
            byte[] create(byte[] request) throws Exception
            {
                return createCrl(intermediateCertificate, intermediateKeyPair.getPrivate());
            }
        });
        server.createContext(SUB_CA_CRL, new Handler("application/pkix-crl")
        {
            @Override
            byte[] create(byte[] request) throws Exception
            {
                return createCrl(subCaCertificate, subCaKeyPair.getPrivate());
            }
        });
        server.createContext(OCSP, new Handler("application/ocsp-response")
        {
            @Override
            byte[] create(byte[] request) throws Exception
            {
                return createOcspResponse(request);
            }
        });
        server.createContext(TSA, new Handler("application/timestamp-reply")
        {
            @Override
            byte[] create(byte[] request) throws Exception
            {
                return createTimeStampResponse(request);
            }
        });
        for (String path : Arrays.asList(ROOT_CRT, INTERMEDIATE_CRT, ROOT_CRL, INTERMEDIATE_CRL,
                SUB_CA_CRL, OCSP, TSA))
        {
            SigUtils.allowURL(baseUrl + path);
        }
        server.start();
        LOG.info("Test PKI started at " + baseUrl);
    }

    /**
     * Creates a PKCS#12 key store with a new signing key and a certificate chain of the signing
     * certificate, the intermediate CA and the root CA.
     *
     * @param pin the password of the key store and of the key.
     * @param withOcsp whether the signing certificate has an OCSP URL. It always has a CRL
     * distribution point.
     * @return the key store.
     * @throws IOException if the key store can't be created.
     * @throws GeneralSecurityException if the key or the certificate can't be created.
     */
    public KeyStore createSignerKeyStore(char[] pin, boolean withOcsp)
            throws IOException, GeneralSecurityException
    {
        KeyPair keyPair = generateKeyPair();
        X509Certificate certificate = issueSignerCertificate(keyPair.getPublic(), withOcsp);
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry("signer", keyPair.getPrivate(), pin,
                new Certificate[] { certificate, intermediateCertificate, rootCertificate });
        return keyStore;
    }

    /**
     * Creates a PKCS#12 key store with a new signing key issued by the sub CA, and a certificate
     * chain of the signing certificate, the sub CA and the intermediate CA, without the root CA.
     * Neither the signing certificate nor the sub CA certificate has a CA issuers URL, only the
     * intermediate CA certificate has one. So the root CA certificate must be downloaded while the
     * issuers of the signing certificate and of the sub CA certificate are processed. The signing
     * certificate has a CRL distribution point and no OCSP URL.
     *
     * @param pin the password of the key store and of the key.
     * @return the key store.
     * @throws IOException if the key store can't be created.
     * @throws GeneralSecurityException if the key or the certificate can't be created.
     */
    public KeyStore createSubCaSignerKeyStore(char[] pin)
            throws IOException, GeneralSecurityException
    {
        KeyPair keyPair = generateKeyPair();
        X509v3CertificateBuilder builder = createBuilder(
                new JcaX509CertificateHolder(subCaCertificate).getSubject(),
                new X500Name("CN=PDFBox Test Sub CA Signer"), keyPair.getPublic());
        addKeyIdentifiers(builder, keyPair.getPublic(), subCaCertificate);
        builder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.nonRepudiation));
        builder.addExtension(Extension.cRLDistributionPoints, false,
                crlDistributionPoint(SUB_CA_CRL));
        X509Certificate certificate = sign(builder, subCaKeyPair.getPrivate());
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        keyStore.setKeyEntry("signer", keyPair.getPrivate(), pin,
                new Certificate[] { certificate, subCaCertificate, intermediateCertificate });
        return keyStore;
    }

    /**
     * Issues a signing certificate for a new key.
     *
     * @param withOcsp whether the certificate has an OCSP URL. It always has a CRL distribution
     * point.
     * @return the certificate.
     * @throws IOException if the certificate can't be created.
     * @throws GeneralSecurityException if the key or the certificate can't be created.
     */
    public X509Certificate issueSignerCertificate(boolean withOcsp)
            throws IOException, GeneralSecurityException
    {
        return issueSignerCertificate(generateKeyPair().getPublic(), withOcsp);
    }

    /**
     * Revokes a certificate issued by the intermediate CA. Both its CRL and the OCSP responder
     * report it from now on.
     *
     * @param certificate the certificate.
     * @param revocationDate the date of the revocation.
     */
    public void revoke(X509Certificate certificate, Date revocationDate)
    {
        revocations.put(certificate.getSerialNumber(), revocationDate);
    }

    /**
     * Makes the TSA answer with a nonce that differs from the one in the request, like a broken or
     * malicious TSA. The client must reject such responses.
     *
     * @param tsaNonceMismatch whether to answer with a wrong nonce.
     */
    public void setTsaNonceMismatch(boolean tsaNonceMismatch)
    {
        this.tsaNonceMismatch = tsaNonceMismatch;
    }

    /**
     * Makes the TSA sign with a certificate that has no OCSP URL, only a CRL distribution point, so
     * that its revocation status must be checked with the CRL.
     *
     * @param tsaCrlOnly whether to use the certificate without OCSP URL.
     */
    public void setTsaCrlOnly(boolean tsaCrlOnly)
    {
        this.tsaCrlOnly = tsaCrlOnly;
    }

    public String getTsaUrl()
    {
        return baseUrl + TSA;
    }

    public X509Certificate getRootCertificate()
    {
        return rootCertificate;
    }

    public X509Certificate getIntermediateCertificate()
    {
        return intermediateCertificate;
    }

    public X509Certificate getTsaCertificate()
    {
        return tsaCertificate;
    }

    @Override
    public void close()
    {
        server.stop(0);
    }

    private X509Certificate issueSignerCertificate(PublicKey publicKey, boolean withOcsp)
            throws IOException, GeneralSecurityException
    {
        X509v3CertificateBuilder builder = createIssuedBuilder("CN=PDFBox Test Signer", publicKey);
        builder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.nonRepudiation));
        addRevocationInformation(builder, withOcsp);
        return sign(builder, intermediateKeyPair.getPrivate());
    }

    private static KeyPair generateKeyPair() throws GeneralSecurityException
    {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
        keyPairGenerator.initialize(2048);
        return keyPairGenerator.generateKeyPair();
    }

    private X509v3CertificateBuilder createBuilder(X500Name issuer, X500Name subject,
            PublicKey publicKey)
    {
        long now = System.currentTimeMillis();
        return new JcaX509v3CertificateBuilder(issuer, nextSerialNumber(),
                new Date(now - VALIDITY_MS), new Date(now + VALIDITY_MS), subject, publicKey);
    }

    private X509v3CertificateBuilder createIssuedBuilder(String subject, PublicKey publicKey)
            throws IOException, GeneralSecurityException
    {
        X509v3CertificateBuilder builder = createBuilder(
                new JcaX509CertificateHolder(intermediateCertificate).getSubject(),
                new X500Name(subject), publicKey);
        addKeyIdentifiers(builder, publicKey, intermediateCertificate);
        return builder;
    }

    private void addKeyIdentifiers(X509v3CertificateBuilder builder, PublicKey publicKey,
            X509Certificate issuerCertificate) throws IOException, GeneralSecurityException
    {
        builder.addExtension(Extension.subjectKeyIdentifier, false,
                extensionUtils.createSubjectKeyIdentifier(publicKey));
        builder.addExtension(Extension.authorityKeyIdentifier, false,
                extensionUtils.createAuthorityKeyIdentifier(issuerCertificate));
    }

    private void addRevocationInformation(X509v3CertificateBuilder builder, boolean withOcsp)
            throws IOException
    {
        AccessDescription caIssuers =
                new AccessDescription(AccessDescription.id_ad_caIssuers, uri(INTERMEDIATE_CRT));
        AccessDescription[] accessDescriptions = withOcsp
                ? new AccessDescription[] {
                    new AccessDescription(AccessDescription.id_ad_ocsp, uri(OCSP)), caIssuers }
                : new AccessDescription[] { caIssuers };
        builder.addExtension(Extension.authorityInfoAccess, false,
                new AuthorityInformationAccess(accessDescriptions));
        builder.addExtension(Extension.cRLDistributionPoints, false,
                crlDistributionPoint(INTERMEDIATE_CRL));
    }

    private GeneralName uri(String path)
    {
        return new GeneralName(GeneralName.uniformResourceIdentifier, baseUrl + path);
    }

    private CRLDistPoint crlDistributionPoint(String path)
    {
        return new CRLDistPoint(new DistributionPoint[] { new DistributionPoint(
                new DistributionPointName(new GeneralNames(uri(path))), null, null) });
    }

    private BigInteger nextSerialNumber()
    {
        return BigInteger.valueOf(serialNumber.incrementAndGet());
    }

    private static ContentSigner contentSigner(PrivateKey privateKey)
            throws GeneralSecurityException
    {
        try
        {
            return new JcaContentSignerBuilder(SIGNATURE_ALGORITHM).build(privateKey);
        }
        catch (OperatorCreationException ex)
        {
            throw new GeneralSecurityException(ex);
        }
    }

    private static X509Certificate sign(X509v3CertificateBuilder builder, PrivateKey issuerKey)
            throws GeneralSecurityException
    {
        return new JcaX509CertificateConverter()
                .getCertificate(builder.build(contentSigner(issuerKey)));
    }

    private byte[] createCrl(X509Certificate issuerCertificate, PrivateKey issuerKey)
            throws IOException, GeneralSecurityException
    {
        long now = System.currentTimeMillis();
        X509v2CRLBuilder builder = new JcaX509v2CRLBuilder(issuerCertificate,
                new Date(now - TimeUnit.MINUTES.toMillis(1)));
        builder.setNextUpdate(new Date(now + RESPONSE_VALIDITY_MS));
        builder.addExtension(Extension.authorityKeyIdentifier, false,
                extensionUtils.createAuthorityKeyIdentifier(issuerCertificate));
        builder.addExtension(Extension.cRLNumber, false, new CRLNumber(nextSerialNumber()));
        if (issuerCertificate == intermediateCertificate)
        {
            for (Map.Entry<BigInteger, Date> revocation : revocations.entrySet())
            {
                builder.addCRLEntry(revocation.getKey(), revocation.getValue(),
                        CRLReason.keyCompromise);
            }
        }
        return builder.build(contentSigner(issuerKey)).getEncoded();
    }

    private byte[] createOcspResponse(byte[] request) throws Exception
    {
        OCSPReq ocspRequest = new OCSPReq(request);
        X509CertificateHolder issuerHolder = new JcaX509CertificateHolder(intermediateCertificate);
        X509CertificateHolder responderHolder = new JcaX509CertificateHolder(ocspCertificate);
        BasicOCSPRespBuilder builder = new BasicOCSPRespBuilder(
                new RespID(responderHolder.getSubject()));
        long now = System.currentTimeMillis();
        Date thisUpdate = new Date(now - TimeUnit.MINUTES.toMillis(1));
        Date nextUpdate = new Date(now + RESPONSE_VALIDITY_MS);
        for (Req req : ocspRequest.getRequestList())
        {
            CertificateID certificateID = req.getCertID();
            CertificateStatus status;
            if (!certificateID.matchesIssuer(issuerHolder, digestCalculatorProvider))
            {
                status = new UnknownStatus();
            }
            else
            {
                Date revocationDate = revocations.get(certificateID.getSerialNumber());
                status = revocationDate == null
                        ? CertificateStatus.GOOD
                        : new RevokedStatus(revocationDate, CRLReason.keyCompromise);
            }
            builder.addResponse(certificateID, status, thisUpdate, nextUpdate, null);
        }
        Extension nonce = ocspRequest.getExtension(OCSPObjectIdentifiers.id_pkix_ocsp_nonce);
        if (nonce != null)
        {
            builder.setResponseExtensions(new Extensions(nonce));
        }
        BasicOCSPResp basicResponse = builder.build(contentSigner(ocspKeyPair.getPrivate()),
                new X509CertificateHolder[] { responderHolder }, new Date(now));
        return new OCSPRespBuilder().build(OCSPRespBuilder.SUCCESSFUL, basicResponse).getEncoded();
    }

    private byte[] createTimeStampResponse(byte[] request) throws Exception
    {
        TimeStampRequest timeStampRequest = new TimeStampRequest(request);
        if (tsaNonceMismatch && timeStampRequest.getNonce() != null)
        {
            TimeStampRequestGenerator generator = new TimeStampRequestGenerator();
            generator.setCertReq(timeStampRequest.getCertReq());
            timeStampRequest = generator.generate(timeStampRequest.getMessageImprintAlgOID(),
                    timeStampRequest.getMessageImprintDigest(),
                    timeStampRequest.getNonce().add(BigInteger.ONE));
        }
        X509Certificate signingCertificate = tsaCrlOnly ? tsaCrlOnlyCertificate : tsaCertificate;
        TimeStampTokenGenerator tokenGenerator = new TimeStampTokenGenerator(
                new JcaSimpleSignerInfoGeneratorBuilder().build(SIGNATURE_ALGORITHM,
                        tsaKeyPair.getPrivate(), signingCertificate),
                digestCalculatorProvider.get(
                        new DefaultDigestAlgorithmIdentifierFinder().find("SHA-256")),
                TSA_POLICY);
        List<X509Certificate> chain =
                Arrays.asList(signingCertificate, intermediateCertificate, rootCertificate);
        tokenGenerator.addCertificates(new JcaCertStore(chain));
        return new TimeStampResponseGenerator(tokenGenerator, TSPAlgorithms.ALLOWED)
                .generate(timeStampRequest, nextSerialNumber(), new Date()).getEncoded();
    }

    /**
     * Answers a request with the bytes created by {@link #create(byte[])}.
     */
    private abstract static class Handler implements HttpHandler
    {
        private final String contentType;

        Handler(String contentType)
        {
            this.contentType = contentType;
        }

        abstract byte[] create(byte[] request) throws Exception;

        @Override
        public void handle(HttpExchange exchange) throws IOException
        {
            try
            {
                InputStream in = exchange.getRequestBody();
                byte[] request;
                try
                {
                    request = IOUtils.toByteArray(in);
                }
                finally
                {
                    in.close();
                }
                byte[] response;
                try
                {
                    response = create(request);
                }
                catch (Exception e)
                {
                    LOG.error("Test PKI failed to answer " + exchange.getRequestURI(), e);
                    exchange.sendResponseHeaders(HttpURLConnection.HTTP_INTERNAL_ERROR, -1);
                    return;
                }
                exchange.getResponseHeaders().set("Content-Type", contentType);
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_OK, response.length);
                OutputStream out = exchange.getResponseBody();
                try
                {
                    out.write(response);
                }
                finally
                {
                    out.close();
                }
            }
            finally
            {
                exchange.close();
            }
        }
    }
}
