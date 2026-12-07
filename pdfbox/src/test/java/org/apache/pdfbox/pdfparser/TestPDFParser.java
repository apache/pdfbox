/*****************************************************************************
 * 
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 * 
 * http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 * 
 ****************************************************************************/

package org.apache.pdfbox.pdfparser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilenameFilter;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.util.zip.DeflaterOutputStream;

import org.apache.pdfbox.cos.COSDocument;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.io.RandomAccessBufferedFileInputStream;
import org.apache.pdfbox.io.RandomAccessRead;
import org.apache.pdfbox.io.ScratchFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.util.DateConverter;
import org.junit.Before;
import org.junit.Test;

public class TestPDFParser
{
    private static final String PATH_OF_PDF = "src/test/resources/input/yaddatest.pdf";
    private static final File tmpDirectory = new File(System.getProperty("java.io.tmpdir"));
    private static final File TARGETPDFDIR = new File("target/pdfs");

    private int numberOfTmpFiles = 0;

    /**
     * Initialize the number of tmp file before the test
     * 
     * @throws Exception
     */
    @Before
    public void setUp() throws Exception
    {
        numberOfTmpFiles = getNumberOfTempFile();
    }

    /**
     * Count the number of temporary files
     * 
     * @return
     */
    private int getNumberOfTempFile()
    {
        int result = 0;
        File[] tmpPdfs = tmpDirectory.listFiles(new FilenameFilter()
        {
            @Override
            public boolean accept(File dir, String name)
            {
                return name.startsWith(COSParser.TMP_FILE_PREFIX)
                        && name.endsWith("pdf");
            }
        });

        if (tmpPdfs != null)
        {
            result = tmpPdfs.length;
        }

        return result;
    }

    @Test
    public void testPDFParserFile() throws IOException
    {
        executeParserTest(new RandomAccessBufferedFileInputStream(new File(PATH_OF_PDF)), MemoryUsageSetting.setupMainMemoryOnly());
    }

    @Test
    public void testPDFParserInputStream() throws IOException
    {
        executeParserTest(new RandomAccessBufferedFileInputStream(new FileInputStream(PATH_OF_PDF)), MemoryUsageSetting.setupMainMemoryOnly());
    }

    @Test
    public void testPDFParserFileScratchFile() throws IOException
    {
        executeParserTest(new RandomAccessBufferedFileInputStream(new File(PATH_OF_PDF)), MemoryUsageSetting.setupTempFileOnly());
    }

    @Test
    public void testPDFParserInputStreamScratchFile() throws IOException
    {
        executeParserTest(new RandomAccessBufferedFileInputStream(new FileInputStream(PATH_OF_PDF)), MemoryUsageSetting.setupTempFileOnly());
    }
    
    @Test
    public void testPDFParserMissingCatalog() throws IOException, URISyntaxException
    {
        // PDFBOX-3060
        PDDocument.load(new File(TestPDFParser.class.getResource("MissingCatalog.pdf").toURI())).close();
    }

    /**
     * Test whether /Info dictionary is retrieved correctly when rebuilding the trailer of a corrupt
     * file. An incorrect algorithm would result in an outline dictionary being mistaken for an
     * /Info.
     *
     * @throws IOException
     */
    @Test
    public void testPDFBox3208() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR,"PDFBOX-3208-L33MUTT2SVCWGCS6UIYL5TH3PNPXHIS6.pdf"));

        PDDocumentInformation di = doc.getDocumentInformation();
        assertEquals("Liquent Enterprise Services", di.getAuthor());
        assertEquals("Liquent services server", di.getCreator());
        assertEquals("Amyuni PDF Converter version 4.0.0.9", di.getProducer());
        assertEquals("", di.getKeywords());
        assertEquals("", di.getSubject());
        assertEquals("892B77DE781B4E71A1BEFB81A51A5ABC_20140326022424.docx", di.getTitle());
        assertEquals(DateConverter.toCalendar("D:20140326142505-02'00'"), di.getCreationDate());
        assertEquals(DateConverter.toCalendar("20140326172513Z"), di.getModificationDate());

        doc.close();
    }

    /**
     * Test whether the /Info is retrieved correctly when rebuilding the trailer of a corrupt file,
     * despite the /Info dictionary not having a modification date.
     *
     * @throws IOException
     */
    @Test
    public void testPDFBox3940() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR,"PDFBOX-3940-079977.pdf"));
        PDDocumentInformation di = doc.getDocumentInformation();
        assertEquals("Unknown", di.getAuthor());
        assertEquals("C:REGULA~1IREGSFR_EQ_EM.WP", di.getCreator());
        assertEquals("Acrobat PDFWriter 3.02 for Windows", di.getProducer());
        assertEquals("", di.getKeywords());
        assertEquals("", di.getSubject());
        assertEquals("C:REGULA~1IREGSFR_EQ_EM.PDF", di.getTitle());
        assertEquals(DateConverter.toCalendar("Tuesday, July 28, 1998 4:00:09 PM"), di.getCreationDate());

        doc.close();
    }

    /**
     * PDFBOX-3783: test parsing of file with trash after %%EOF.
     * 
     * @throws IOException 
     */
    @Test
    public void testPDFBox3783() throws IOException
    {
        PDDocument.load(new File(TARGETPDFDIR,"PDFBOX-3783-72GLBIGUC6LB46ELZFBARRJTLN4RBSQM.pdf")).close();
    }

    /**
     * PDFBOX-3785, PDFBOX-3957:
     * Test whether truncated file with several revisions has correct page count.
     * 
     * @throws IOException 
     */
    @Test
    public void testPDFBox3785() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR,"PDFBOX-3785-202097.pdf"));
        assertEquals(11, doc.getNumberOfPages());
        doc.close();
    }

    /**
     * PDFBOX-3947: test parsing of file with broken object stream.
     *
     * @throws IOException 
     */
    @Test
    public void testPDFBox3947() throws IOException
    {
        PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-3947-670064.pdf")).close();
    }

    /**
     * PDFBOX-3948: test parsing of file with object stream containing some unexpected newlines.
     * 
     * @throws IOException 
     */
    @Test
    public void testPDFBox3948() throws IOException
    {
        PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-3948-EUWO6SQS5TM4VGOMRD3FLXZHU35V2CP2.pdf")).close();
    }

    /**
     * PDFBOX-3949: test parsing of file with incomplete object stream.
     * 
     * @throws IOException 
     */
    @Test
    public void testPDFBox3949() throws IOException
    {
        PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-3949-MKFYUGZWS3OPXLLVU2Z4LWCTVA5WNOGF.pdf")).close();
    }

    /**
     * PDFBOX-3950: test parsing and rendering of truncated file with missing pages.
     * 
     * @throws IOException 
     */
    @Test
    public void testPDFBox3950() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-3950-23EGDHXSBBYQLKYOKGZUOVYVNE675PRD.pdf"));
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
        doc.close();
    }

    /**
     * PDFBOX-3951: test parsing of truncated file.
     * 
     * @throws IOException 
     */
    @Test
    public void testPDFBox3951() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-3951-FIHUZWDDL2VGPOE34N6YHWSIGSH5LVGZ.pdf"));
        assertEquals(143, doc.getNumberOfPages());
        doc.close();
    }

    /**
     * PDFBOX-3964: test parsing of broken file.
     * 
     * @throws IOException 
     */
    @Test
    public void testPDFBox3964() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-3964-c687766d68ac766be3f02aaec5e0d713_2.pdf"));
        assertEquals(10, doc.getNumberOfPages());
        doc.close();
    }

    /**
     * Test whether /Info dictionary is retrieved correctly in brute force search for the
     * Info/Catalog dictionaries.
     *
     * @throws IOException
     */
    @Test
    public void testPDFBox3977() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR,"PDFBOX-3977-63NGFQRI44HQNPIPEJH5W2TBM6DJZWMI.pdf"));
        PDDocumentInformation di = doc.getDocumentInformation();
        assertEquals("QuarkXPress(tm) 6.52", di.getCreator());
        assertEquals("Acrobat Distiller 7.0 pour Macintosh", di.getProducer());
        assertEquals("Fich sal Fabr corr1 (Page 6)", di.getTitle());
        assertEquals(DateConverter.toCalendar("D:20070608151915+02'00'"), di.getCreationDate());
        assertEquals(DateConverter.toCalendar("D:20080604152122+02'00'"), di.getModificationDate());
        doc.close();
    }

    /**
     * Test parsing the "genko_oc_shiryo1.pdf" file, which is susceptible to regression.
     * 
     * @throws IOException 
     */
    @Test
    public void testParseGenko() throws IOException
    {
        PDDocument.load(new File(TARGETPDFDIR, "genko_oc_shiryo1.pdf")).close();
    }

    /**
     * Test parsing the file from PDFBOX-4338, which brought an
     * ArrayIndexOutOfBoundsException before the bug was fixed.
     *
     * @throws IOException
     */
    @Test
    public void testPDFBox4338() throws IOException
    {
        PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-4338.pdf")).close();
    }

    /**
     * Test parsing the file from PDFBOX-4339, which brought a
     * NullPointerException before the bug was fixed.
     *
     * @throws IOException
     */
    @Test
    public void testPDFBox4339() throws IOException
    {
        PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-4339.pdf")).close();
    }

    /**
     * Test parsing the "WXMDXCYRWFDCMOSFQJ5OAJIAFXYRZ5OA.pdf" file, which is susceptible to
     * regression.
     *
     * @throws IOException
     */
    @Test
    public void testPDFBox4153() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-4153-WXMDXCYRWFDCMOSFQJ5OAJIAFXYRZ5OA.pdf"));
        PDDocumentOutline documentOutline = doc.getDocumentCatalog().getDocumentOutline();
        PDOutlineItem firstChild = documentOutline.getFirstChild();
        assertEquals("Main Menu", firstChild.getTitle());
        doc.close();
    }

    /**
     * Test that PDFBOX-4490 has 3 pages.
     *
     * @throws IOException
     */
    @Test
    public void testPDFBox4490() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-4490.pdf"));
        assertEquals(3, doc.getNumberOfPages());
        doc.close();
    }

    private void executeParserTest(RandomAccessRead source, MemoryUsageSetting memUsageSetting) throws IOException
    {
        ScratchFile scratchFile = new ScratchFile(memUsageSetting);
        PDFParser pdfParser = new PDFParser(source, scratchFile);
        pdfParser.parse();
        COSDocument doc = pdfParser.getDocument();
        assertNotNull(doc);
        doc.close();
        source.close();
        // number tmp file must be the same
        assertEquals(numberOfTmpFiles, getNumberOfTempFile());
    }

    /**
     * PDFBOX-5025: Test for "74191endobj"
     *
     * @throws IOException 
     */
    @Test
    public void testPDFBox5025() throws IOException
    {
        PDDocument doc = PDDocument.load(new File(TARGETPDFDIR, "PDFBOX-5025.pdf"));
        assertEquals(1, doc.getNumberOfPages());
        PDFont font = doc.getPage(0).getResources().getFont(COSName.getPDFName("F1"));
        int length1 = font.getFontDescriptor().getFontFile2().getCOSObject().getInt(COSName.LENGTH1);
        assertEquals(74191, length1);
        doc.close();
    }

    /**
     * The catalog refers to 1000 objects which an xref stream marks as part of an object stream
     * which doesn't contain them. The object stream must not be read again for each of them.
     *
     * @throws Exception
     */
    @Test
    public void testObjectsMissingInObjectStream() throws Exception
    {
        ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();
        Method getAllocatedBytes;
        try
        {
            // com.sun.management.ThreadMXBean, not available on all JVMs
            getAllocatedBytes = Class.forName("com.sun.management.ThreadMXBean")
                    .getMethod("getThreadAllocatedBytes", long.class);
        }
        catch (ClassNotFoundException ex)
        {
            getAllocatedBytes = null;
        }
        assumeTrue(getAllocatedBytes != null
                && getAllocatedBytes.getDeclaringClass().isInstance(threadBean));
        // load and initialize the classes first
        PDDocument.load(createObjectStreamPDF(1)).close();

        byte[] pdf = createObjectStreamPDF(1000);
        long threadId = Thread.currentThread().getId();
        long allocatedBefore = (Long) getAllocatedBytes.invoke(threadBean, threadId);
        PDDocument doc = PDDocument.load(pdf);
        long allocated = (Long) getAllocatedBytes.invoke(threadBean, threadId) - allocatedBefore;
        try
        {
            assertEquals(0, doc.getNumberOfPages());
            assertTrue(allocated + " bytes allocated", allocated < 16 * 1024 * 1024);
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * An encrypted document whose startxref is missing must still be decrypted after the trailer
     * was rebuilt, also if the trailer has no /Info entry, which is optional.
     *
     * @throws IOException
     */
    @Test
    public void testRebuildTrailerOfEncryptedDocument() throws IOException
    {
        for (int keyLength : new int[] { 128, 256 })
        {
            for (boolean withInfo : new boolean[] { false, true })
            {
                String message = keyLength + " bit, " + (withInfo ? "with" : "without") + " /Info";
                byte[] pdf = createEncryptedPDF(keyLength, withInfo);
                String text = new String(pdf, "ISO-8859-1");
                assertTrue(message, text.contains("trailer"));
                assertEquals(message, withInfo, text.contains("/Info"));
                byte[] broken = text.replace("startxref", "startxxef").getBytes("ISO-8859-1");
                PDDocument doc = PDDocument.load(broken, "user");
                try
                {
                    assertTrue(message, doc.isEncrypted());
                    assertEquals(message, "Secret text", new PDFTextStripper().getText(doc).trim());
                    if (withInfo)
                    {
                        assertEquals(message, "Secret title",
                                doc.getDocumentInformation().getTitle());
                    }
                }
                finally
                {
                    doc.close();
                }
            }
        }
    }

    /**
     * An encrypted document using a cross-reference stream has no trailer. The encryption
     * dictionary and the ID have to be taken from the cross-reference stream, if its startxref is
     * missing. The files were created with PDFBox 4.0, with 128 and 256 bit keys, and startxref
     * was replaced by startxxef.
     *
     * @throws IOException
     * @throws URISyntaxException
     */
    @Test
    public void testRebuildTrailerOfEncryptedDocumentWithXRefStream()
            throws IOException, URISyntaxException
    {
        for (String name : new String[] { "EncryptedXRefStream-128.pdf",
                "EncryptedXRefStream-256.pdf" })
        {
            PDDocument doc = PDDocument.load(
                    new File(TestPDFParser.class.getResource(name).toURI()), "user");
            try
            {
                assertTrue(name, doc.isEncrypted());
                assertEquals(name, "Secret text", new PDFTextStripper().getText(doc).trim());
                assertEquals(name, "Secret title", doc.getDocumentInformation().getTitle());
            }
            finally
            {
                doc.close();
            }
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
    public void testRebuildTrailerUsesNewestTrailerWithoutInfo() throws IOException
    {
        String pdf = createPrevLoopPDF();
        assertTrue(!pdf.contains("/Info"));
        PDDocument doc = PDDocument.load(pdf.getBytes("US-ASCII"));
        try
        {
            assertEquals("New text", new PDFTextStripper().getText(doc).trim());
        }
        finally
        {
            doc.close();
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

    private static byte[] createEncryptedPDF(int keyLength, boolean withInfo) throws IOException
    {
        PDDocument doc = new PDDocument();
        try
        {
            if (withInfo)
            {
                doc.getDocumentInformation().setTitle("Secret title");
            }
            PDPage page = new PDPage();
            doc.addPage(page);
            PDPageContentStream cs = new PDPageContentStream(doc, page);
            cs.beginText();
            cs.setFont(PDType1Font.HELVETICA, 12);
            cs.newLineAtOffset(100, 700);
            cs.showText("Secret text");
            cs.endText();
            cs.close();
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner", "user",
                    new AccessPermission());
            policy.setEncryptionKeyLength(keyLength);
            doc.protect(policy);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            doc.save(baos);
            return baos.toByteArray();
        }
        finally
        {
            doc.close();
        }
    }

    /**
     * Creates a PDF with the object stream 1, which contains the catalog 2, the pages 3 and a
     * string 4 of 100000 bytes, and the xref stream 5. The xref stream marks the given number of
     * further objects as part of the object stream, the catalog refers to them.
     */
    private static byte[] createObjectStreamPDF(int missingObjects) throws IOException
    {
        StringBuilder missing = new StringBuilder();
        for (int i = 0; i < missingObjects; i++)
        {
            missing.append(i + 6).append(" 0 R ");
        }
        String[] objects = { "<< /Type /Catalog /Pages 3 0 R /Missing [" + missing + "] >>",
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
        DeflaterOutputStream out = new DeflaterOutputStream(compressed);
        out.write((header.toString() + body).getBytes("US-ASCII"));
        out.close();

        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        pdf.write("%PDF-1.5\n".getBytes("US-ASCII"));
        int objectStreamOffset = pdf.size();
        pdf.write(("1 0 obj\n<< /Type /ObjStm /N " + objects.length + " /First " + header.length()
                + " /Filter /FlateDecode /Length " + compressed.size() + " >>\nstream\n")
                .getBytes("US-ASCII"));
        compressed.writeTo(pdf);
        pdf.write("\nendstream\nendobj\n".getBytes("US-ASCII"));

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
                + xref.size() + " >>\nstream\n").getBytes("US-ASCII"));
        xref.writeTo(pdf);
        pdf.write(("\nendstream\nendobj\nstartxref\n" + xrefOffset + "\n%%EOF\n")
                .getBytes("US-ASCII"));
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
}
