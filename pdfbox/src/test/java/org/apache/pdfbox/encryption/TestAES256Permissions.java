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
package org.apache.pdfbox.encryption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.PDEncryption;
import org.apache.pdfbox.pdmodel.encryption.StandardDecryptionMaterial;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.encryption.StandardSecurityHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Tests that the access permissions of documents encrypted with AES-256 are verified with the
 * encrypted /Perms entry.
 */
class TestAES256Permissions
{
    private static final String OWNER_PASSWORD = "owner";
    private static final String USER_PASSWORD = "user";

    private static byte[] encryptedPDF;
    private static COSDictionary encryptionDictionary;
    private static COSArray documentID;

    @BeforeAll
    static void createEncryptedPDF() throws IOException
    {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument())
        {
            doc.addPage(new PDPage());
            AccessPermission permission = new AccessPermission();
            permission.setCanPrint(false);
            permission.setCanModify(false);
            StandardProtectionPolicy policy =
                    new StandardProtectionPolicy(OWNER_PASSWORD, USER_PASSWORD, permission);
            policy.setEncryptionKeyLength(256);
            doc.protect(policy);
            doc.save(baos);
        }
        encryptedPDF = baos.toByteArray();
        try (PDDocument doc = Loader.loadPDF(encryptedPDF, OWNER_PASSWORD))
        {
            assertEquals(6, doc.getEncryption().getRevision());
            encryptionDictionary = new COSDictionary();
            encryptionDictionary.addAll(doc.getEncryption().getCOSObject());
            documentID = doc.getDocument().getDocumentID();
        }
    }

    private static AccessPermission getPermission(COSDictionary dictionary, String password)
            throws IOException
    {
        StandardSecurityHandler handler = new StandardSecurityHandler();
        handler.prepareForDecryption(new PDEncryption(dictionary), documentID,
                new StandardDecryptionMaterial(password));
        return handler.getCurrentAccessPermission();
    }

    private static COSDictionary copyEncryptionDictionary()
    {
        COSDictionary copy = new COSDictionary();
        copy.addAll(encryptionDictionary);
        return copy;
    }

    private static void assertRestrictedPermission(AccessPermission permission)
    {
        assertFalse(permission.isOwnerPermission());
        assertFalse(permission.canPrint());
        assertFalse(permission.canModify());
        assertTrue(permission.canExtractContent());
        assertTrue(permission.canFillInForm());
    }

    private static void assertNoPermission(AccessPermission permission)
    {
        assertFalse(permission.canPrint());
        assertFalse(permission.canModify());
        assertFalse(permission.canExtractContent());
        assertFalse(permission.canModifyAnnotations());
        assertFalse(permission.canFillInForm());
        assertFalse(permission.canExtractForAccessibility());
        assertFalse(permission.canAssembleDocument());
        assertFalse(permission.canPrintFaithful());
    }

    @Test
    void testPermissionsOfUnchangedDocument() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(encryptedPDF, USER_PASSWORD))
        {
            assertRestrictedPermission(doc.getCurrentAccessPermission());
        }
        try (PDDocument doc = Loader.loadPDF(encryptedPDF, OWNER_PASSWORD))
        {
            assertTrue(doc.getCurrentAccessPermission().isOwnerPermission());
        }
        assertRestrictedPermission(getPermission(copyEncryptionDictionary(), USER_PASSWORD));
    }

    @Test
    void testPermissionsVerifiedWithPerms() throws IOException
    {
        COSDictionary dictionary = copyEncryptionDictionary();
        dictionary.setInt(COSName.P, -1);
        assertRestrictedPermission(getPermission(dictionary, USER_PASSWORD));
        assertTrue(getPermission(dictionary, OWNER_PASSWORD).isOwnerPermission());
    }

    @Test
    void testInvalidPerms() throws IOException
    {
        COSDictionary dictionary = copyEncryptionDictionary();
        dictionary.setItem(COSName.PERMS, new COSString(new byte[16]));
        assertNoPermission(getPermission(dictionary, USER_PASSWORD));
        assertTrue(getPermission(dictionary, OWNER_PASSWORD).isOwnerPermission());

        dictionary.setInt(COSName.P, -1);
        assertNoPermission(getPermission(dictionary, USER_PASSWORD));
    }

    @Test
    void testMissingPerms() throws IOException
    {
        COSDictionary dictionary = copyEncryptionDictionary();
        dictionary.removeItem(COSName.PERMS);
        assertNoPermission(getPermission(dictionary, USER_PASSWORD));
        assertTrue(getPermission(dictionary, OWNER_PASSWORD).isOwnerPermission());
    }
}
