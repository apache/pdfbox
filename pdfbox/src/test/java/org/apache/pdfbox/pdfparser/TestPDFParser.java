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

package org.apache.pdfbox.pdfparser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.zip.DeflaterOutputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDocument;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.util.DateConverter;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import org.junit.jupiter.api.Test;

class TestPDFParser
{
    private static final File TARGETPDFDIR = new File("target/pdfs");

    @Test
    void testPDFParserMissingCatalog()
    {
        // PDFBOX-3060
        assertDoesNotThrow(() ->
            Loader.loadPDF(new File(TestPDFParser.class.getResource("MissingCatalog.pdf").toURI()))
                    .close());
    }

    /**
     * Test whether /Info dictionary is retrieved correctly when rebuilding the trailer of a corrupt
     * file. An incorrect algorithm would result in an outline dictionary being mistaken for an
     * /Info.
     *
     * @throws IOException
     */
    @Test
    void testPDFBox3208() throws IOException
    {
        try (PDDocument doc = Loader
                .loadPDF(new File(TARGETPDFDIR, "PDFBOX-3208-L33MUTT2SVCWGCS6UIYL5TH3PNPXHIS6.pdf")))
        {
            PDDocumentInformation di = doc.getDocumentInformation();
            assertEquals("Liquent Enterprise Services", di.getAuthor());
            assertEquals("Liquent services server", di.getCreator());
            assertEquals("Amyuni PDF Converter version 4.0.0.9", di.getProducer());
            assertEquals("", di.getKeywords());
            assertEquals("", di.getSubject());
            assertEquals("892B77DE781B4E71A1BEFB81A51A5ABC_20140326022424.docx", di.getTitle());
            assertEquals(DateConverter.toCalendar("D:20140326142505-02'00'"), di.getCreationDate());
            assertEquals(DateConverter.toCalendar("20140326172513Z"), di.getModificationDate());
        }
    }

    /**
     * Test whether the /Info is retrieved correctly when rebuilding the trailer of a corrupt file,
     * despite the /Info dictionary not having a modification date.
     *
     * @throws IOException
     */
    @Test
    void testPDFBox3940() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-3940-079977.pdf")))
        {
            PDDocumentInformation di = doc.getDocumentInformation();
            assertEquals("Unknown", di.getAuthor());
            assertEquals("C:REGULA~1IREGSFR_EQ_EM.WP", di.getCreator());
            assertEquals("Acrobat PDFWriter 3.02 for Windows", di.getProducer());
            assertEquals("", di.getKeywords());
            assertEquals("", di.getSubject());
            assertEquals("C:REGULA~1IREGSFR_EQ_EM.PDF", di.getTitle());
            assertEquals(DateConverter.toCalendar("Tuesday, July 28, 1998 4:00:09 PM"), di.getCreationDate());
        }
    }

    /**
     * PDFBOX-3783: test parsing of file with trash after %%EOF.
     */
    @Test
    void testPDFBox3783()
    {
        assertDoesNotThrow(() ->
        {
            Loader.loadPDF(
                    new File(TARGETPDFDIR, "PDFBOX-3783-72GLBIGUC6LB46ELZFBARRJTLN4RBSQM.pdf"))
                    .close();
        });
    }

    /**
     * PDFBOX-3785, PDFBOX-3957:
     * Test whether truncated file with several revisions has correct page count.
     * 
     * @throws IOException 
     */
    @Test
    void testPDFBox3785() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-3785-202097.pdf")))
        {
            assertEquals(11, doc.getNumberOfPages());
        }
    }

    /**
     * PDFBOX-3947: test parsing of file with broken object stream.
     */
    @Test
    void testPDFBox3947()
    {
        assertDoesNotThrow(() ->
        {
            Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-3947-670064.pdf")).close();
        });
    }

    /**
     * PDFBOX-3948: test parsing of file with object stream containing some unexpected newlines.
     */
    @Test
    void testPDFBox3948()
    {
        assertDoesNotThrow(() ->
        {
            Loader.loadPDF(
                    new File(TARGETPDFDIR, "PDFBOX-3948-EUWO6SQS5TM4VGOMRD3FLXZHU35V2CP2.pdf"))
                    .close();
        });
    }

    /**
     * PDFBOX-3949: test parsing of file with incomplete object stream.
     */
    @Test
    void testPDFBox3949()
    {
        assertDoesNotThrow(() ->
        {
            Loader.loadPDF(
                    new File(TARGETPDFDIR, "PDFBOX-3949-MKFYUGZWS3OPXLLVU2Z4LWCTVA5WNOGF.pdf"))
                    .close();
        });
    }

    /**
     * PDFBOX-3950: test parsing and rendering of truncated file with missing pages.
     * 
     * @throws IOException 
     */
    @Test
    void testPDFBox3950() throws IOException
    {
        try (PDDocument doc = Loader
                .loadPDF(new File(TARGETPDFDIR, "PDFBOX-3950-23EGDHXSBBYQLKYOKGZUOVYVNE675PRD.pdf")))
        {
            assertEquals(4, doc.getNumberOfPages());
            PDFRenderer renderer = new PDFRenderer(doc);
            for (int i = 0; i < doc.getNumberOfPages(); ++i)
            {
                try
                {
                    renderer.renderImage(i);
                }
                catch (IOException ex)
                {
                    if (i == 3 && ex.getMessage().equals("Missing descendant font array"))
                    {
                        continue;
                    }
                    throw ex;
                }
            }
        }
    }

    /**
     * PDFBOX-3951: test parsing of truncated file.
     * 
     * @throws IOException 
     */
    @Test
    void testPDFBox3951() throws IOException
    {
        try (PDDocument doc = Loader
                .loadPDF(new File(TARGETPDFDIR, "PDFBOX-3951-FIHUZWDDL2VGPOE34N6YHWSIGSH5LVGZ.pdf")))
        {
            assertEquals(143, doc.getNumberOfPages());
        }
    }

    /**
     * PDFBOX-3964: test parsing of broken file.
     * 
     * @throws IOException 
     */
    @Test
    void testPDFBox3964() throws IOException
    {
        try (PDDocument doc = Loader
                .loadPDF(new File(TARGETPDFDIR, "PDFBOX-3964-c687766d68ac766be3f02aaec5e0d713_2.pdf")))
        {
            assertEquals(10, doc.getNumberOfPages());
        }
    }

    /**
     * Test whether /Info dictionary is retrieved correctly in brute force search for the
     * Info/Catalog dictionaries.
     *
     * @throws IOException
     */
    @Test
    void testPDFBox3977() throws IOException
    {
        try (PDDocument doc = Loader
                .loadPDF(new File(TARGETPDFDIR, "PDFBOX-3977-63NGFQRI44HQNPIPEJH5W2TBM6DJZWMI.pdf")))
        {
            PDDocumentInformation di = doc.getDocumentInformation();
            assertEquals("QuarkXPress(tm) 6.52", di.getCreator());
            assertEquals("Acrobat Distiller 7.0 pour Macintosh", di.getProducer());
            assertEquals("Fich sal Fabr corr1 (Page 6)", di.getTitle());
            assertEquals(DateConverter.toCalendar("D:20070608151915+02'00'"), di.getCreationDate());
            assertEquals(DateConverter.toCalendar("D:20080604152122+02'00'"), di.getModificationDate());
        }
    }

    /**
     * Test parsing the "genko_oc_shiryo1.pdf" file, which is susceptible to regression.
     */
    @Test
    void testParseGenko()
    {
        assertDoesNotThrow(() ->
        {
            Loader.loadPDF(new File(TARGETPDFDIR, "genko_oc_shiryo1.pdf")).close();
        });
    }

    /**
     * Test parsing the file from PDFBOX-4338, which brought an
     * ArrayIndexOutOfBoundsException before the bug was fixed.
     */
    @Test
    void testPDFBox4338()
    {
        assertDoesNotThrow(() ->
        {
            Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-4338.pdf")).close();
        });
    }

    /**
     * Test parsing the file from PDFBOX-4339, which brought a
     * NullPointerException before the bug was fixed.
     */
    @Test
    void testPDFBox4339()
    {
        assertDoesNotThrow(() ->
        {
            Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-4339.pdf")).close();
        });
    }

    /**
     * Test parsing the "WXMDXCYRWFDCMOSFQJ5OAJIAFXYRZ5OA.pdf" file, which is susceptible to
     * regression.
     *
     * @throws IOException
     */
    @Test
    void testPDFBox4153() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-4153-WXMDXCYRWFDCMOSFQJ5OAJIAFXYRZ5OA.pdf")))
        {
            PDDocumentOutline documentOutline = doc.getDocumentCatalog().getDocumentOutline();
            PDOutlineItem firstChild = documentOutline.getFirstChild();
            assertEquals("Main Menu", firstChild.getTitle());
        }
    }

    /**
     * Test that PDFBOX-4490 has 3 pages.
     *
     * @throws IOException
     */
    @Test
    void testPDFBox4490() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-4490.pdf")))
        {
            assertEquals(3, doc.getNumberOfPages());
        }
    }

    /**
     * PDFBOX-5025: Test for "74191endobj"
     *
     * @throws IOException 
     */
    @Test
    void testPDFBox5025() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-5025.pdf")))
        {
            assertEquals(1, doc.getNumberOfPages());
            PDFont font = doc.getPage(0).getResources().getFont(COSName.getPDFName("F1"));
            int length1 = font.getFontDescriptor().getFontFile2().getCOSObject().getInt(COSName.LENGTH1);
            assertEquals(74191, length1);
        }   
    }

    /**
     * An xref stream that marks 1000 objects as part of an object stream which doesn't contain
     * them. The object stream must not be read again for each of them.
     *
     * @throws IOException
     */
    @Test
    void testObjectsMissingInObjectStream() throws IOException
    {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(threadBean.isThreadAllocatedMemorySupported());
        threadBean.setThreadAllocatedMemoryEnabled(true);
        int missingObjects = 1000;
        try (PDDocument doc = Loader.loadPDF(createObjectStreamPDF(missingObjects)))
        {
            assertEquals(0, doc.getNumberOfPages());
            COSDocument cosDocument = doc.getDocument();
            // the first lookup of a missing object initializes the classes
            cosDocument.getObjectFromPool(new COSObjectKey(6, 0)).getObject();

            long threadId = Thread.currentThread().getId();
            long allocatedBefore = threadBean.getThreadAllocatedBytes(threadId);
            for (int i = 7; i < 6 + missingObjects; i++)
            {
                cosDocument.getObjectFromPool(new COSObjectKey(i, 0)).getObject();
            }
            long allocated = threadBean.getThreadAllocatedBytes(threadId) - allocatedBefore;
            assertTrue(allocated < 16 * 1024 * 1024, allocated + " bytes allocated");
        }
    }

    /**
     * Creates a PDF with the object stream 1, which contains the catalog 2, the pages 3 and a
     * string 4 of 100000 bytes, and the xref stream 5. The xref stream marks the given number of
     * further objects as part of the object stream.
     */
    private static byte[] createObjectStreamPDF(int missingObjects) throws IOException
    {
        String[] objects = { "<< /Type /Catalog /Pages 3 0 R >>",
                "<< /Type /Pages /Kids [] /Count 0 >>",
                "(" + new String(new char[100000]).replace('\0', 'a') + ")" };
        StringBuilder header = new StringBuilder();
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < objects.length; i++)
        {
            header.append(i + 2).append(' ').append(body.length()).append(' ');
            body.append(objects[i]).append('\n');
        }
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(compressed))
        {
            out.write((header.toString() + body).getBytes(StandardCharsets.US_ASCII));
        }

        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        pdf.write("%PDF-1.5\n".getBytes(StandardCharsets.US_ASCII));
        int objectStreamOffset = pdf.size();
        pdf.write(("1 0 obj\n<< /Type /ObjStm /N " + objects.length + " /First " + header.length()
                + " /Filter /FlateDecode /Length " + compressed.size() + " >>\nstream\n")
                .getBytes(StandardCharsets.US_ASCII));
        compressed.writeTo(pdf);
        pdf.write("\nendstream\nendobj\n".getBytes(StandardCharsets.US_ASCII));

        int xrefOffset = pdf.size();
        int size = 6 + missingObjects;
        ByteArrayOutputStream xref = new ByteArrayOutputStream();
        writeXrefEntry(xref, 0, 0, 0xFFFF);
        writeXrefEntry(xref, 1, objectStreamOffset, 0);
        for (int i = 0; i < objects.length; i++)
        {
            writeXrefEntry(xref, 2, 1, i);
        }
        writeXrefEntry(xref, 1, xrefOffset, 0);
        for (int i = 0; i < missingObjects; i++)
        {
            writeXrefEntry(xref, 2, 1, 0);
        }
        pdf.write(("5 0 obj\n<< /Type /XRef /Size " + size + " /W [1 4 2] /Root 2 0 R /Length "
                + xref.size() + " >>\nstream\n").getBytes(StandardCharsets.US_ASCII));
        xref.writeTo(pdf);
        pdf.write(("\nendstream\nendobj\nstartxref\n" + xrefOffset + "\n%%EOF\n")
                .getBytes(StandardCharsets.US_ASCII));
        return pdf.toByteArray();
    }

    private static void writeXrefEntry(ByteArrayOutputStream xref, int type, int field2,
            int field3)
    {
        xref.write(type);
        xref.write(field2 >>> 24);
        xref.write(field2 >>> 16);
        xref.write(field2 >>> 8);
        xref.write(field2);
        xref.write(field3 >>> 8);
        xref.write(field3);
    }

    /**
     * A chain of 1000 xref tables whose /Prev offsets point one byte behind the previous table.
     * The file must not be searched again for each broken offset.
     *
     * @throws IOException
     */
    @Test
    void testBrokenPrevChain() throws IOException
    {
        byte[] pdf = createBrokenPrevChainPDF(1000, 100000);
        CountingRandomAccessReadBuffer source = new CountingRandomAccessReadBuffer(pdf);
        try (PDDocument doc = Loader.loadPDF(source))
        {
            assertEquals(0, doc.getNumberOfPages());
        }
        assertTrue(source.bytesRead < 10L * pdf.length, source.bytesRead + " bytes read");
    }

    /**
     * Creates a PDF with a comment of the given length and a chain of the given number of xref
     * tables. Each /Prev offset points one byte behind the start of the previous xref table.
     */
    private static byte[] createBrokenPrevChainPDF(int sections, int commentLength)
    {
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        write(pdf, "%PDF-1.4\n%" + new String(new char[commentLength]).replace('\0', 'a') + "\n");
        int catalog = pdf.size();
        write(pdf, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        int pages = pdf.size();
        write(pdf, "2 0 obj\n<< /Type /Pages /Kids [] /Count 0 >>\nendobj\n");
        int previous = pdf.size();
        write(pdf, String.format("xref\n0 3\n0000000000 65535 f\r\n%010d 00000 n\r\n"
                + "%010d 00000 n\r\ntrailer\n<< /Size 3 /Root 1 0 R >>\n", catalog, pages));
        for (int i = 1; i < sections; i++)
        {
            int offset = pdf.size();
            write(pdf, "xref\n0 1\n0000000000 65535 f\r\ntrailer\n<< /Size 3 /Root 1 0 R /Prev "
                    + (previous + 1) + " >>\n");
            previous = offset;
        }
        write(pdf, "startxref\n" + previous + "\n%%EOF\n");
        return pdf.toByteArray();
    }

    /**
     * An encrypted document whose startxref is missing must still be decrypted after the trailer
     * was rebuilt, also if the trailer has no /Info entry, which is optional.
     *
     * @throws IOException
     */
    @Test
    void testRebuildTrailerOfEncryptedDocument() throws IOException
    {
        for (int keyLength : new int[] { 128, 256 })
        {
            for (boolean withInfo : new boolean[] { false, true })
            {
                String message = keyLength + " bit, " + (withInfo ? "with" : "without") + " /Info";
                byte[] pdf = createEncryptedPDF(keyLength, withInfo,
                        CompressParameters.NO_COMPRESSION);
                String text = new String(pdf, StandardCharsets.ISO_8859_1);
                assertTrue(text.contains("trailer"), message);
                assertEquals(withInfo, text.contains("/Info"), message);
                byte[] broken = text.replace("startxref", "startxxef")
                        .getBytes(StandardCharsets.ISO_8859_1);
                try (PDDocument doc = Loader.loadPDF(broken, "user"))
                {
                    assertTrue(doc.isEncrypted(), message);
                    assertEquals("Secret text", new PDFTextStripper().getText(doc).trim(),
                            message);
                    if (withInfo)
                    {
                        assertEquals("Secret title", doc.getDocumentInformation().getTitle(),
                                message);
                    }
                }
            }
        }
    }

    /**
     * An encrypted document with a cross-reference stream whose startxref is missing must still be
     * decrypted after the trailer was rebuilt from the cross-reference stream dictionary.
     *
     * @throws IOException
     */
    @Test
    void testRebuildTrailerOfEncryptedDocumentWithXRefStream() throws IOException
    {
        for (int keyLength : new int[] { 128, 256 })
        {
            String message = keyLength + " bit";
            byte[] pdf = createEncryptedPDF(keyLength, true, CompressParameters.DEFAULT_COMPRESSION);
            String text = new String(pdf, StandardCharsets.ISO_8859_1);
            assertTrue(text.contains("/XRef"), message);
            assertTrue(!text.contains("trailer"), message);
            byte[] broken = text.replace("startxref", "startxxef")
                    .getBytes(StandardCharsets.ISO_8859_1);
            try (PDDocument doc = Loader.loadPDF(broken, "user"))
            {
                assertTrue(doc.isEncrypted(), message);
                assertEquals("Secret text", new PDFTextStripper().getText(doc).trim(), message);
                assertEquals("Secret title", doc.getDocumentInformation().getTitle(), message);
            }
        }
    }

    /**
     * An empty object of an encrypted document must be treated as null object, as it is done for
     * documents which aren't encrypted.
     *
     * @throws IOException
     */
    @Test
    void testEmptyObjectInEncryptedDocument() throws IOException
    {
        byte[] pdf = createEncryptedPDF(128, true, CompressParameters.NO_COMPRESSION);
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        // replace the content of the info dictionary with spaces to keep all offsets
        int infoRef = text.lastIndexOf("/Info ") + 6;
        String infoObj = "\n" + text.substring(infoRef, text.indexOf(' ', infoRef)) + " 0 obj";
        int start = text.indexOf(infoObj) + infoObj.length();
        int end = text.indexOf("endobj", start);
        assertTrue(text.substring(start, end).contains("/Title"));
        String broken = text.substring(0, start) + " ".repeat(end - start) + text.substring(end);
        try (PDDocument doc = Loader.loadPDF(broken.getBytes(StandardCharsets.ISO_8859_1), "user"))
        {
            assertTrue(doc.isEncrypted());
            assertNull(doc.getDocumentInformation().getTitle());
            assertEquals("Secret text", new PDFTextStripper().getText(doc).trim());
        }
    }

    /**
     * A document with two revisions whose /Prev entries point to each other, and whose trailers
     * have no /Info entry, which is optional. The trailer is rebuilt, and the newer revision must
     * be used.
     *
     * @throws IOException
     */
    @Test
    void testRebuildTrailerUsesNewestTrailerWithoutInfo() throws IOException
    {
        String pdf = createPrevLoopPDF();
        assertTrue(!pdf.contains("/Info"));
        try (PDDocument doc = Loader.loadPDF(pdf.getBytes(StandardCharsets.US_ASCII)))
        {
            assertEquals("New text", new PDFTextStripper().getText(doc).trim());
        }
    }

    /**
     * Creates a PDF with an incremental update which replaces the catalog, the pages, the page and
     * its content with objects of generation 1. The /Prev entry of the first trailer points to the
     * second xref table, so that the two revisions point to each other.
     */
    private static String createPrevLoopPDF()
    {
        String prevPlaceholder = "PREV------";
        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        int[] xrefOffsets = new int[2];
        String[] texts = { "Old text", "New text" };
        for (int generation = 0; generation < 2; generation++)
        {
            String ref = " " + generation + " R";
            int objectCount = generation == 0 ? 5 : 4;
            int[] offsets = new int[objectCount];
            offsets[0] = pdf.length();
            pdf.append("1 ").append(generation).append(" obj\n<< /Type /Catalog /Pages 2")
                    .append(ref).append(" >>\nendobj\n");
            offsets[1] = pdf.length();
            pdf.append("2 ").append(generation).append(" obj\n<< /Type /Pages /Kids [3")
                    .append(ref).append("] /Count 1 >>\nendobj\n");
            offsets[2] = pdf.length();
            pdf.append("3 ").append(generation).append(" obj\n<< /Type /Page /Parent 2")
                    .append(ref).append(" /MediaBox [0 0 612 792] /Contents 4").append(ref)
                    .append(" /Resources << /Font << /F1 5 0 R >> >> >>\nendobj\n");
            String content = "BT /F1 12 Tf 100 700 Td (" + texts[generation] + ") Tj ET";
            offsets[3] = pdf.length();
            pdf.append("4 ").append(generation).append(" obj\n<< /Length ")
                    .append(content.length()).append(" >>\nstream\n").append(content)
                    .append("\nendstream\nendobj\n");
            if (generation == 0)
            {
                offsets[4] = pdf.length();
                pdf.append("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\n")
                        .append("endobj\n");
            }
            xrefOffsets[generation] = pdf.length();
            if (generation == 0)
            {
                pdf.append("xref\n0 6\n0000000000 65535 f\r\n");
            }
            else
            {
                pdf.append("xref\n1 4\n");
            }
            for (int offset : offsets)
            {
                pdf.append(String.format("%010d %05d n\r\n", offset, generation));
            }
            pdf.append("trailer\n<< /Size 6 /Root 1").append(ref).append(" /Prev ")
                    .append(generation == 0 ? prevPlaceholder : String.valueOf(xrefOffsets[0]))
                    .append(" >>\nstartxref\n").append(xrefOffsets[generation])
                    .append("\n%%EOF\n");
        }
        // leading zeros keep the offsets of the second revision unchanged
        return pdf.toString().replace(prevPlaceholder, String.format("%010d", xrefOffsets[1]));
    }

    private static byte[] createEncryptedPDF(int keyLength, boolean withInfo,
            CompressParameters compression) throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            if (withInfo)
            {
                doc.getDocumentInformation().setTitle("Secret title");
            }
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page))
            {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(100, 700);
                cs.showText("Secret text");
                cs.endText();
            }
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner", "user",
                    new AccessPermission());
            policy.setEncryptionKeyLength(keyLength);
            doc.protect(policy);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos, compression);
            return baos.toByteArray();
        }
    }

    private static void write(ByteArrayOutputStream out, String text)
    {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        out.write(bytes, 0, bytes.length);
    }

    /**
     * Counts the bytes read from the buffer.
     */
    private static class CountingRandomAccessReadBuffer extends RandomAccessReadBuffer
    {
        private long bytesRead = 0;

        CountingRandomAccessReadBuffer(byte[] input)
        {
            super(input);
        }

        @Override
        public int read() throws IOException
        {
            int b = super.read();
            if (b != -1)
            {
                bytesRead++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int offset, int length) throws IOException
        {
            int n = super.read(b, offset, length);
            if (n > 0)
            {
                bytesRead += n;
            }
            return n;
        }
    }
}
