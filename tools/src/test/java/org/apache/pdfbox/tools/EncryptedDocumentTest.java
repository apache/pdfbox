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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.concurrent.Callable;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.fdf.FDFDocument;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import picocli.CommandLine;

/**
 * Tests how the command-line tools handle encrypted documents.
 */
class EncryptedDocumentTest
{
    private static final String OWNER = "owner";
    private static final String USER = "user";

    @TempDir
    File dir;

    private final PrintStream originalErr = System.err;
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @BeforeEach
    void setUpStreams()
    {
        err.reset();
        System.setErr(new PrintStream(err));
    }

    @AfterEach
    void restoreStreams()
    {
        System.setErr(originalErr);
    }

    @Test
    void testDecryptNeedsOwnerPassword() throws IOException
    {
        // all permissions are granted, but that doesn't replace the owner password
        File in = createEncrypted("all.pdf", new AccessPermission());
        File out = new File(dir, "out.pdf");
        assertEquals(1, run(new Decrypt(), "-i", in.getPath(), "-o", out.getPath(),
                "-password", USER));
        assertFalse(out.exists());

        assertEquals(0, run(new Decrypt(), "-i", in.getPath(), "-o", out.getPath(),
                "-password", OWNER));
        try (PDDocument doc = Loader.loadPDF(out))
        {
            assertFalse(doc.isEncrypted());
        }
    }

    @Test
    void testDecodeAndDecompressNeedOwnerPassword() throws IOException
    {
        File in = createEncrypted("all.pdf", new AccessPermission());
        File out = new File(dir, "out.pdf");
        assertEquals(4, run(new WriteDecodedDoc(), "-password", USER, in.getPath(),
                out.getPath()));
        assertFalse(out.exists());
        assertEquals(1, run(new DecompressObjectstreams(), "-i", in.getPath(), "-o",
                out.getPath(), "-password", USER));
        assertFalse(out.exists());

        assertEquals(0, run(new WriteDecodedDoc(), "-password", OWNER, in.getPath(),
                out.getPath()));
        assertNotEncrypted(out);
        assertEquals(0, run(new DecompressObjectstreams(), "-i", in.getPath(), "-o",
                out.getPath(), "-password", OWNER));
        assertNotEncrypted(out);
    }

    @Test
    void testSplit() throws IOException
    {
        AccessPermission noAssembly = new AccessPermission();
        noAssembly.setCanAssembleDocument(false);
        File restricted = createEncrypted("restricted.pdf", noAssembly);
        assertEquals(1, run(new PDFSplit(), "-i", restricted.getPath(), "-password", USER));
        assertFalse(new File(dir, "restricted-1.pdf").exists());

        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File in = createEncrypted("in.pdf", noExtraction);

        // the user password keeps the encryption, with a random owner password
        assertEquals(0, run(new PDFSplit(), "-i", in.getPath(), "-password", USER));
        assertTrue(err.toString().contains("random owner password"));
        File part = new File(dir, "in-1.pdf");
        assertUserAccess(part, USER, noExtraction);
        assertThrows(InvalidPasswordException.class, () -> Loader.loadPDF(part, OWNER).close());

        // the owner password is kept if given
        assertEquals(0, run(new PDFSplit(), "-i", in.getPath(), "-password", USER,
                "-ownerPassword", OWNER));
        assertUserAccess(part, USER, noExtraction);
        assertOwnerAccess(part, OWNER);

        // a wrong owner password is refused
        assertTrue(part.delete());
        assertEquals(1, run(new PDFSplit(), "-i", in.getPath(), "-password", USER,
                "-ownerPassword", USER));
        assertFalse(part.exists());
    }

    @Test
    void testMerge() throws IOException
    {
        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        AccessPermission noModification = new AccessPermission();
        noModification.setCanModify(false);
        File in1 = createEncrypted("in1.pdf", noExtraction);
        File in2 = createEncrypted("in2.pdf", noModification);
        File out = new File(dir, "out.pdf");

        // the output only grants what both inputs grant
        assertEquals(0, run(new PDFMerger(), "-i", in1.getPath(), "-i", in2.getPath(), "-o",
                out.getPath(), "-password", USER));
        AccessPermission expected = new AccessPermission();
        expected.setCanExtractContent(false);
        expected.setCanModify(false);
        assertUserAccess(out, USER, expected);
        try (PDDocument doc = Loader.loadPDF(out, USER))
        {
            assertEquals(4, doc.getNumberOfPages());
        }

        AccessPermission noAssembly = new AccessPermission();
        noAssembly.setCanAssembleDocument(false);
        File restricted = createEncrypted("restricted.pdf", noAssembly);
        assertTrue(out.delete());
        assertEquals(1, run(new PDFMerger(), "-i", in1.getPath(), "-i", restricted.getPath(),
                "-o", out.getPath(), "-password", USER));
        assertFalse(out.exists());
    }

    @Test
    void testOverlay() throws IOException
    {
        AccessPermission noModification = new AccessPermission();
        noModification.setCanModify(false);
        File restricted = createEncrypted("restricted.pdf", noModification);
        File overlay = createEncrypted("overlay.pdf", new AccessPermission(), "Overlay text");
        File out = new File(dir, "out.pdf");
        assertEquals(1, run(new OverlayPDF(), "-i", restricted.getPath(), "-default",
                overlay.getPath(), "-o", out.getPath(), "-password", USER));
        assertFalse(out.exists());

        AccessPermission noPrinting = new AccessPermission();
        noPrinting.setCanPrint(false);
        File in = createEncrypted("in.pdf", noPrinting);
        assertEquals(0, run(new OverlayPDF(), "-i", in.getPath(), "-default",
                overlay.getPath(), "-o", out.getPath(), "-password", USER));
        assertUserAccess(out, USER, noPrinting);
        try (PDDocument doc = Loader.loadPDF(out, USER))
        {
            assertTrue(new PDFTextStripper().getText(doc).contains("Overlay text"));
        }

        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File restrictedOverlay = createEncrypted("restrictedOverlay.pdf", noExtraction);
        assertTrue(out.delete());
        assertEquals(1, run(new OverlayPDF(), "-i", in.getPath(), "-default",
                restrictedOverlay.getPath(), "-o", out.getPath(), "-password", USER));
        assertFalse(out.exists());
    }

    @Test
    void testFormData() throws IOException
    {
        File fdf = new File(dir, "data.fdf");
        try (FDFDocument fdfDocument = new FDFDocument())
        {
            fdfDocument.save(fdf);
        }
        File out = new File(dir, "out.pdf");

        AccessPermission noFillIn = new AccessPermission();
        noFillIn.setCanFillInForm(false);
        File restricted = createEncrypted("restricted.pdf", noFillIn);
        assertEquals(1, run(new ImportFDF(), "-i", restricted.getPath(), "--data",
                fdf.getPath(), "-o", out.getPath(), "-password", USER));
        assertFalse(out.exists());

        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File in = createEncrypted("in.pdf", noExtraction);
        assertEquals(0, run(new ImportFDF(), "-i", in.getPath(), "--data", fdf.getPath(),
                "-o", out.getPath(), "-password", USER));
        assertUserAccess(out, USER, noExtraction);

        assertEquals(1, run(new ExportFDF(), "-i", in.getPath(), "-o",
                new File(dir, "out.fdf").getPath(), "-password", USER));
        assertFalse(new File(dir, "out.fdf").exists());
    }

    @Test
    void testRender() throws IOException
    {
        AccessPermission noExtraction = new AccessPermission();
        noExtraction.setCanExtractContent(false);
        File in = createEncrypted("in.pdf", noExtraction);
        assertEquals(1, run(new PDFToImage(), "-i", in.getPath(), "-password", USER));
        assertFalse(new File(dir, "in-1.jpg").exists());
    }

    private int run(Callable<Integer> tool, String... args)
    {
        return new CommandLine(tool).execute(args);
    }

    private File createEncrypted(String name, AccessPermission permission) throws IOException
    {
        return createEncrypted(name, permission, null);
    }

    private File createEncrypted(String name, AccessPermission permission, String text)
            throws IOException
    {
        File file = new File(dir, name);
        try (PDDocument doc = new PDDocument())
        {
            doc.addPage(new PDPage());
            doc.addPage(new PDPage());
            if (text != null)
            {
                try (PDPageContentStream cs = new PDPageContentStream(doc, doc.getPage(0)))
                {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    cs.newLineAtOffset(100, 700);
                    cs.showText(text);
                    cs.endText();
                }
            }
            StandardProtectionPolicy policy = new StandardProtectionPolicy(OWNER, USER, permission);
            policy.setEncryptionKeyLength(256);
            doc.protect(policy);
            doc.save(file);
        }
        return file;
    }

    private static void assertNotEncrypted(File file) throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(file))
        {
            assertFalse(doc.isEncrypted());
        }
    }

    private static void assertUserAccess(File file, String password, AccessPermission expected)
            throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(file, password))
        {
            assertTrue(doc.isEncrypted());
            AccessPermission ap = doc.getCurrentAccessPermission();
            assertTrue(ap.isReadOnly(), "opened with the owner password");
            assertEquals(expected.getPermissionBytes(), ap.getPermissionBytes());
        }
    }

    private static void assertOwnerAccess(File file, String password) throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(file, password))
        {
            assertTrue(doc.isEncrypted());
            assertFalse(doc.getCurrentAccessPermission().isReadOnly(),
                    "not opened with the owner password");
        }
    }
}
