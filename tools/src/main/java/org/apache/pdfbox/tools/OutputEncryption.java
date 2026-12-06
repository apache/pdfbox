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
package org.apache.pdfbox.tools;

import java.io.IOException;
import java.io.PrintStream;
import java.security.SecureRandom;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.encryption.StandardSecurityHandler;

/**
 * The encryption of a PDF written by a command-line tool. If an input is encrypted, the output
 * is encrypted as well, with the permissions which all encrypted inputs grant.
 * <ul>
 * <li>If the owner password was given with -ownerPassword, the output gets it as owner password,
 * and the password given with -password as user password.</li>
 * <li>If the inputs were opened with the owner password given with -password, the output gets it
 * as owner password, without user password.</li>
 * <li>Otherwise the output gets the user password and a random owner password.</li>
 * </ul>
 * Checking whether the tool may process the inputs at all is up to the tool.
 */
final class OutputEncryption
{
    private final String password;
    private final String ownerPassword;
    private AccessPermission permission = null;
    private boolean openedAsOwner = true;
    private boolean noteWritten = false;

    /**
     * Constructor.
     *
     * @param password the value of -password, may be null
     * @param ownerPassword the value of -ownerPassword, may be null
     */
    OutputEncryption(String password, String ownerPassword)
    {
        this.password = password == null ? "" : password;
        this.ownerPassword = ownerPassword;
    }

    /**
     * Tells whether the document isn't encrypted or was opened with the owner password.
     *
     * @param document the document
     * @return true if the document isn't encrypted or was opened with the owner password
     * @throws IOException if the security handler can't be determined
     */
    static boolean isOwner(PDDocument document) throws IOException
    {
        if (!document.isEncrypted())
        {
            return true;
        }
        AccessPermission ap = document.getCurrentAccessPermission();
        Object securityHandler = document.getEncryption().getSecurityHandler();
        if (securityHandler instanceof StandardSecurityHandler)
        {
            // the permissions are read only unless the document was opened with the owner password
            return !ap.isReadOnly();
        }
        // there is no owner password with certificates
        return ap.isOwnerPermission();
    }

    /**
     * Adds an input document. Unencrypted documents are ignored.
     *
     * @param document the input document
     * @throws IOException if the security handler can't be determined
     */
    void addInput(PDDocument document) throws IOException
    {
        if (!document.isEncrypted())
        {
            return;
        }
        // the permissions of the document, also if it was opened with the owner password
        int permissionBytes = document.getEncryption().getPermissions();
        if (permission == null)
        {
            permission = new AccessPermission(permissionBytes);
        }
        else
        {
            permission = new AccessPermission(permission.getPermissionBytes() & permissionBytes);
        }
        openedAsOwner &= isOwner(document);
    }

    /**
     * Applies the encryption to the output document, before it is saved. If no input is encrypted,
     * any encryption the output has is removed.
     *
     * @param output the output document
     * @param messages where to write notes about the passwords of the output
     * @throws IOException if the output can't be encrypted
     */
    void apply(PDDocument output, PrintStream messages) throws IOException
    {
        if (permission == null)
        {
            if (output.isEncrypted())
            {
                output.setAllSecurityToBeRemoved(true);
            }
            return;
        }
        String owner;
        String user;
        if (ownerPassword != null)
        {
            owner = ownerPassword;
            user = password;
        }
        else if (openedAsOwner)
        {
            owner = password;
            user = "";
            writeNote(messages, "Note: the output is encrypted with the given password as owner"
                    + " password and without user password.");
        }
        else
        {
            owner = createRandomPassword();
            user = password;
            writeNote(messages, "Note: the output is encrypted with a random owner password,"
                    + " use -ownerPassword to keep the owner password of the input.");
        }
        StandardProtectionPolicy policy = new StandardProtectionPolicy(owner, user,
                new AccessPermission(permission.getPermissionBytes()));
        policy.setEncryptionKeyLength(256);
        output.protect(policy);
    }

    private void writeNote(PrintStream messages, String note)
    {
        if (!noteWritten)
        {
            messages.println(note);
            noteWritten = true;
        }
    }

    private static String createRandomPassword()
    {
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        StringBuilder sb = new StringBuilder();
        for (byte b : random)
        {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
