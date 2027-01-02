/*
 * Copyright 2014 The Apache Software Foundation.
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
package org.apache.pdfbox.multipdf;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDestinationNameTreeNode;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDestinationDictionary;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.COSObjectable;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureTreeRoot;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationPopup;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationText;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.pdmodel.interactive.form.PDPushButton;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

/**
 * Test suite for Splitter.
 *
 * @author Tilman Hausherr
 */
@Execution(ExecutionMode.CONCURRENT)
class SplitterTest
{
    private static final String SRCDIR = "src/test/resources/input/merge/";
    private static final File TARGETPDFDIR = new File("target/pdfs");
    private static final File TARGET_TEST_OUTPUT = new File("target/test-output");

    @Test
    void testIllegalSplitting()
    {
        Splitter splitter = new Splitter();
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> splitter.setSplitAtPage(0));
        assertEquals("Number of pages is smaller than one", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> splitter.setStartPage(0));
        assertEquals("Start page is smaller than one", ex.getMessage());
        ex = assertThrows(IllegalArgumentException.class, () -> splitter.setEndPage(0));
        assertEquals("End page is smaller than one", ex.getMessage());
        splitter.setStartPage(2);
        splitter.setEndPage(1);
        ex = assertThrows(IllegalArgumentException.class, () -> splitter.split(new PDDocument()));
        assertEquals("End page is smaller than startPage", ex.getMessage());
    }

    @Test
    void testSplitWithStructureTree() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR, "PDFBOX-4417-001031.pdf")))
        {
            Splitter splitter = new Splitter();
            splitter.setStartPage(1);
            splitter.setEndPage(2);
            splitter.setSplitAtPage(2);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(1, splitResult.size());
            try (PDDocument dstDoc = splitResult.get(0))
            {
                assertEquals(2, dstDoc.getNumberOfPages());
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
                // these tests just verify the status quo. Changes should be checked visually with
                // a PDF viewer that can display structural information.
                PDStructureTreeRoot structureTreeRoot = dstDoc.getDocumentCatalog().getStructureTreeRoot();
                assertEquals(126, structureTreeRoot.getIDTree().getTreeAsMap().size());
                assertEquals(2, structureTreeRoot.getParentTree().getTreeAsMap().size());
                assertEquals(6, structureTreeRoot.getRoleMap().size());
            }
        }
    }

    @Test
    void testSplitWithStructureTreeAndDestinations() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR,"PDFBOX-5762-722238.pdf")))
        {
            Splitter splitter = new Splitter();
            splitter.setStartPage(1);
            splitter.setEndPage(2);
            splitter.setSplitAtPage(2);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(1, splitResult.size());
            try (PDDocument dstDoc = splitResult.get(0))
            {
                assertEquals(2, dstDoc.getNumberOfPages());
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
                // these tests just verify the status quo. Changes should be checked visually with
                // a PDF viewer that can display structural information.
                PDStructureTreeRoot structureTreeRoot = dstDoc.getDocumentCatalog().getStructureTreeRoot();
                assertEquals(7, structureTreeRoot.getParentTree().getTreeAsMap().size());
                assertEquals(4, structureTreeRoot.getRoleMap().size());
                
                // check that destinations are fixed (only the two first point to the split doc)
                List<PDAnnotation> annotations = dstDoc.getPage(0).getAnnotations();
                assertEquals(5, annotations.size());
                PDAnnotationLink link1 = (PDAnnotationLink) annotations.get(0);
                PDAnnotationLink link2 = (PDAnnotationLink) annotations.get(1);
                PDAnnotationLink link3 = (PDAnnotationLink) annotations.get(2);
                PDAnnotationLink link4 = (PDAnnotationLink) annotations.get(3);
                PDAnnotationLink link5 = (PDAnnotationLink) annotations.get(4);
                PDPageDestination pd1 = 
                        (PDPageDestination) ((PDActionGoTo) link1.getAction()).getDestination();
                PDPageDestination pd2 = 
                        (PDPageDestination) ((PDActionGoTo) link2.getAction()).getDestination();
                PDPageDestination pd3 = 
                        (PDPageDestination) ((PDActionGoTo) link3.getAction()).getDestination();
                PDPageDestination pd4 = 
                        (PDPageDestination) ((PDActionGoTo) link4.getAction()).getDestination();
                PDPageDestination pd5 = 
                        (PDPageDestination) ((PDActionGoTo) link5.getAction()).getDestination();
                PDPageTree pageTree = dstDoc.getPages();
                assertEquals(0, pageTree.indexOf(pd1.getPage()));
                assertEquals(1, pageTree.indexOf(pd2.getPage()));
                assertNull(pd3.getPage());
                assertNull(pd4.getPage());
                assertNull(pd5.getPage());
            }
        }
    }

    /**
     * PDFBOX-5929: Check that orphan annotations are removed from the structure tree if annotations
     * were removed from the pages (don't do that!).
     *
     * @throws IOException
     */
    @Test
    void testSplitWithStructureTreeAndDestinationsAndRemovedAnnotations() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR,"PDFBOX-5762-722238.pdf")))
        {
            Splitter splitter = new Splitter();
            for (PDPage page : doc.getPages())
            {
                page.setAnnotations(Collections.emptyList());
            }
            splitter.setStartPage(1);
            splitter.setEndPage(2);
            splitter.setSplitAtPage(2);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(1, splitResult.size());
            try (PDDocument dstDoc = splitResult.get(0))
            {
                assertEquals(2, dstDoc.getNumberOfPages());
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
            }
        }
    }

    /**
     * Check for the bug that happened in PDFBOX-5792, where a destination was outside a target
     * document and hit an NPE in the next call of Splitter.fixDestinations().
     *
     * @throws IOException
     */
    @Test
    void testSinglePageSplit() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR, "PDFBOX-5792-240045.pdf")))
        {
            Splitter splitter = new Splitter();
            splitter.setSplitAtPage(1);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(6, splitResult.size());
            for (PDDocument dstDoc : splitResult)
            {
                assertEquals(1, dstDoc.getNumberOfPages());
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
                for (PDAnnotation ann : dstDoc.getPage(0).getAnnotations())
                {
                    PDAnnotationLink link = (PDAnnotationLink) ann;
                    PDActionGoTo action = (PDActionGoTo) link.getAction();
                    PDPageDestination destination = (PDPageDestination) action.getDestination();
                    assertNull(destination.getPage());
                }
            }
            PDStructureTreeRoot structureTreeRoot1 = splitResult.get(0).getDocumentCatalog().getStructureTreeRoot();
            assertEquals(6, structureTreeRoot1.getParentTree().getTreeAsMap().size());
            assertEquals(3, structureTreeRoot1.getRoleMap().size());
            PDStructureTreeRoot structureTreeRoot2 = splitResult.get(1).getDocumentCatalog().getStructureTreeRoot();
            assertEquals(6, structureTreeRoot2.getParentTree().getTreeAsMap().size());
            assertEquals(3, structureTreeRoot2.getRoleMap().size());
            PDStructureTreeRoot structureTreeRoot3 = splitResult.get(2).getDocumentCatalog().getStructureTreeRoot();
            assertEquals(6, structureTreeRoot3.getParentTree().getTreeAsMap().size());
            assertEquals(4, structureTreeRoot3.getRoleMap().size());
            PDStructureTreeRoot structureTreeRoot4 = splitResult.get(3).getDocumentCatalog().getStructureTreeRoot();
            assertEquals(5, structureTreeRoot4.getParentTree().getTreeAsMap().size());
            assertEquals(3, structureTreeRoot4.getRoleMap().size());
            PDStructureTreeRoot structureTreeRoot5 = splitResult.get(4).getDocumentCatalog().getStructureTreeRoot();
            assertEquals(1, structureTreeRoot5.getParentTree().getTreeAsMap().size());
            assertEquals(5, structureTreeRoot5.getRoleMap().size());
            PDStructureTreeRoot structureTreeRoot6 = splitResult.get(5).getDocumentCatalog().getStructureTreeRoot();
            assertEquals(1, structureTreeRoot6.getParentTree().getTreeAsMap().size());
            assertEquals(6, structureTreeRoot6.getRoleMap().size());
            for (PDDocument dstDoc : splitResult)
            {
                dstDoc.close();
            }
        }
    }

    @Test
    void testSplitWithPopupAnnotations() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR, "PDFBOX-5809-509329.pdf")))
        {
            Splitter splitter = new Splitter();
            splitter.setStartPage(3);
            splitter.setEndPage(3);
            splitter.setSplitAtPage(1);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(1, splitResult.size());
            List<PDAnnotation> annotations;
            PDAnnotationText annotationText3;
            PDAnnotationPopup annotationPopup4;
            try (PDDocument dstDoc = splitResult.get(0))
            {
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
                assertEquals(1, dstDoc.getNumberOfPages());
                annotations = dstDoc.getPage(0).getAnnotations();
                assertEquals(5, annotations.size());
                annotationText3 = (PDAnnotationText) annotations.get(3);
                annotationPopup4 = (PDAnnotationPopup) annotations.get(4);
                assertEquals(annotationText3.getPopup(), annotationPopup4);
                assertEquals(annotationPopup4.getParent(), annotationText3);
                assertEquals(annotationText3.getPage(), dstDoc.getPage(0));
            }
            // Check that source document is ok
            annotations = doc.getPage(2).getAnnotations();
            assertEquals(5, annotations.size());
            annotationText3 = (PDAnnotationText) annotations.get(3);
            annotationPopup4 = (PDAnnotationPopup) annotations.get(4);
            assertEquals(annotationText3.getPopup(), annotationPopup4);
            assertEquals(annotationPopup4.getParent(), annotationText3);
            assertEquals(annotationText3.getPage(), doc.getPage(2));
        }
    }

    @Test
    void testSplitWithBrokenDestination() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR, "PDFBOX-5811-362972.pdf")))
        {
            Splitter splitter = new Splitter();
            splitter.setStartPage(2);
            splitter.setEndPage(2);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(1, splitResult.size());
            List<PDAnnotation> annotations;
            try (PDDocument dstDoc = splitResult.get(0))
            {
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
                assertEquals(1, dstDoc.getNumberOfPages());
                annotations = dstDoc.getPage(0).getAnnotations();
                assertEquals(1, annotations.size());
                PDAnnotationLink link = (PDAnnotationLink) annotations.get(0);
                assertNull(link.getDestination());
            }
            // Check source document
            annotations = doc.getPage(1).getAnnotations();
            assertEquals(1, annotations.size());
            PDAnnotationLink link = (PDAnnotationLink) annotations.get(0);
            assertThrows(IOException.class, link::getDestination);
        }
    }

    @Test
    void testSplitWithNamedDestinations() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR, "PDFBOX-5840-410609.pdf")))
        {
            Splitter splitter = new Splitter();
            splitter.setSplitAtPage(6);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(1, splitResult.size());
            List<PDAnnotation> annotations;
            try (PDDocument dstDoc = splitResult.get(0))
            {
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
                assertEquals(6, dstDoc.getNumberOfPages());
                annotations = dstDoc.getPage(0).getAnnotations();
                assertEquals(5, annotations.size());
                PDAnnotationLink link1 = (PDAnnotationLink) annotations.get(0);
                PDAnnotationLink link2 = (PDAnnotationLink) annotations.get(1);
                PDAnnotationLink link3 = (PDAnnotationLink) annotations.get(2);
                PDAnnotationLink link4 = (PDAnnotationLink) annotations.get(3);
                PDAnnotationLink link5 = (PDAnnotationLink) annotations.get(4);
                PDPageDestination pd1 = 
                        (PDPageDestination) ((PDActionGoTo) link1.getAction()).getDestination();
                PDPageDestination pd2 = 
                        (PDPageDestination) ((PDActionGoTo) link2.getAction()).getDestination();
                PDPageDestination pd3 = 
                        (PDPageDestination) ((PDActionGoTo) link3.getAction()).getDestination();
                PDPageDestination pd4 = 
                        (PDPageDestination) ((PDActionGoTo) link4.getAction()).getDestination();
                PDPageDestination pd5 = 
                        (PDPageDestination) ((PDActionGoTo) link5.getAction()).getDestination();
                PDPageTree pageTree = dstDoc.getPages();
                assertEquals(0, pageTree.indexOf(pd1.getPage()));
                assertEquals(1, pageTree.indexOf(pd2.getPage()));
                assertEquals(3, pageTree.indexOf(pd3.getPage()));
                assertEquals(3, pageTree.indexOf(pd4.getPage()));
                assertEquals(5, pageTree.indexOf(pd5.getPage()));

                assertNotNull(dstDoc.getDocumentCatalog().getMetadata());

                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                dstDoc.save(baos);
                try (PDDocument reloadedDoc = Loader.loadPDF(baos.toByteArray()))
                {
                    assertNotNull(reloadedDoc.getDocumentCatalog().getMetadata());
                }

            }
            // Check that source document is unchanged
            annotations = doc.getPage(0).getAnnotations();
            assertEquals(5, annotations.size());
            PDAnnotationLink link = (PDAnnotationLink) annotations.get(0);
            assertTrue(((PDActionGoTo) link.getAction()).getDestination() instanceof PDNamedDestination);
        }
    }

    /**
     * PDFBOX-6009: This test verifies that the destination PDF has a /K tree. Before the change,
     * nodes with the "wrong" /Pg entries were deleted entirely and because this file has a /Pg
     * entry with page 1 at the top, the entire /K tree would be missing.
     *
     * @throws IOException 
     */
    @Test
    void testSplitWithPgEntryAtTheTop() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(TARGETPDFDIR, "PDFBOX-6009.pdf")))
        {
            Splitter splitter = new Splitter();
            splitter.setSplitAtPage(1);
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(3, splitResult.size());
            for (PDDocument dstDoc : splitResult)
            {
                assertEquals(1, dstDoc.getNumberOfPages());
                PDFMergerUtilityTest.checkWithNumberTree(dstDoc);
                PDFMergerUtilityTest.checkForPageOrphans(dstDoc);
            }
            splitResult.forEach(IOUtils::closeQuietly);
        }
    }

    /**
     * PDFBOX-6018: Test split a PDF with popup annotations that are not in the annotations list.
     * Verify that after splitting, they still link back to their markup annotation and these to the
     * page.
     *
     * @throws IOException
     */
    @Test
    void testSplitWithOrphanPopupAnnotation() throws IOException
    {
        try (PDDocument doc = Loader.loadPDF(new File(SRCDIR, "PDFBOX-6018-099267-p9-OrphanPopups.pdf")))
        {
            Splitter splitter = new Splitter();
            List<PDDocument> splitResult = splitter.split(doc);
            assertEquals(1, splitResult.size());
            try (PDDocument dstDoc = splitResult.get(0))
            {
                assertEquals(1, dstDoc.getNumberOfPages());
                PDPage page = dstDoc.getPage(0);
                List<PDAnnotation> annotations = page.getAnnotations();
                assertEquals(2, annotations.size());
                PDAnnotationText ann0 = (PDAnnotationText) annotations.get(0);
                PDAnnotationText ann1 = (PDAnnotationText) annotations.get(1);
                assertEquals(page, ann0.getPage());
                assertEquals(page, ann1.getPage());
                assertEquals(ann0, ann0.getPopup().getParent());
                assertEquals(ann1, ann1.getPopup().getParent());
            }
        }
    }

    /**
     * PDFBOX-6283: Verifies that named destinations (/Names /Dests) pointing to a page are copied
     * to the split document that contains that page, remapped to the imported page, and that
     * destinations pointing to other pages are not carried over.
     */
    @Test
    void testSplitCopiesNamedDestinations() throws IOException
    {
        PDDocument document = new PDDocument();
        PDPage page0 = new PDPage();
        PDPage page1 = new PDPage();
        PDPage page2 = new PDPage();
        document.addPage(page0);
        document.addPage(page1);
        document.addPage(page2);

        List<PDAnnotation> ann0 = new ArrayList<>();
        PDAnnotationLink annLink0 = new PDAnnotationLink();
        annLink0.setDestination(new PDNamedDestination("dest0"));
        annLink0.setRectangle(new PDRectangle(10, 600, 100, 100));
        ann0.add(annLink0);
        page0.setAnnotations(ann0);

        List<PDAnnotation> ann1 = new ArrayList<>();
        PDAnnotationLink annLink1 = new PDAnnotationLink();
        annLink1.setDestination(new PDNamedDestination("dest1"));
        annLink1.setRectangle(new PDRectangle(10, 600, 100, 100));
        ann1.add(annLink1);
        page1.setAnnotations(ann1);

        List<PDAnnotation> ann2 = new ArrayList<>();
        PDAnnotationLink annLink2 = new PDAnnotationLink();
        annLink2.setDestination(new PDNamedDestination("dest2"));
        annLink2.setRectangle(new PDRectangle(10, 600, 100, 100));
        ann2.add(annLink2);
        page2.setAnnotations(ann2);

        PDPageFitDestination dest0 = new PDPageFitDestination();
        dest0.setPage(page0);
        PDPageFitDestination dest1 = new PDPageFitDestination();
        dest1.setPage(page1);
        PDPageFitDestination dest2 = new PDPageFitDestination();
        dest2.setPage(page2);

        Map<String, PDPageDestination> destNames = new LinkedHashMap<>();
        destNames.put("dest0", dest0);
        destNames.put("dest1", dest1);
        destNames.put("dest2", dest2);

        PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
        PDDestinationNameTreeNode dests = new PDDestinationNameTreeNode();
        dests.setNames(destNames);
        names.setDests(dests);
        document.getDocumentCatalog().setNames(names);

        List<PDDocument> split = new Splitter().split(document);
        assertEquals(3, split.size());

        for (int i = 0; i < split.size(); i++)
        {
            PDDocument splitDocument = split.get(i);
            PDDocumentNameDictionary splitNames = splitDocument.getDocumentCatalog().getNames();
            assertNotNull(splitNames, "split document " + i + " should have a name dictionary");
            assertNotNull(splitNames.getDests(), "split document " + i + " should have a dests node");

            Map<String, PDPageDestination> copiedNames = splitNames.getDests().getNames();
            assertNotNull(copiedNames);
            // only the destination pointing to this page should be present
            assertEquals(1, copiedNames.size());

            String expectedName = "dest" + i;
            COSObjectable copied = copiedNames.get(expectedName);
            assertTrue(copied instanceof PDPageFitDestination);
            // the destination must point to the imported page of the split document
            PDPage importedPage = ((PDPageFitDestination) copied).getPage();
            assertSame(splitDocument.getPage(0).getCOSObject(), importedPage.getCOSObject());
            PDAnnotationLink annLink = (PDAnnotationLink) importedPage.getAnnotations().get(0);
            PDNamedDestination namedDestination = (PDNamedDestination) annLink.getDestination();
            assertEquals(expectedName, namedDestination.getNamedDestination());            
        }
    }

    /**
     * PDFBOX-6283: Verifies that named destinations in Root/Dests pointing to a page are copied
     * to the split document that contains that page, remapped to the imported page, and that
     * destinations pointing to other pages are not carried over.
     */
    @Test
    void testSplitCopiesNamedDestinations2() throws IOException
    {
        PDDocument document = new PDDocument();
        PDPage page0 = new PDPage();
        PDPage page1 = new PDPage();
        PDPage page2 = new PDPage();
        document.addPage(page0);
        document.addPage(page1);
        document.addPage(page2);

        PDPageFitDestination dest0 = new PDPageFitDestination();
        dest0.setPage(page0);
        PDPageFitDestination dest1 = new PDPageFitDestination();
        dest1.setPage(page1);
        PDPageFitDestination dest2 = new PDPageFitDestination();
        dest2.setPage(page2);
        
        COSDictionary destDict = new COSDictionary();
        destDict.setItem("dest0", dest0);
        destDict.setItem("dest1", dest1);
        destDict.setItem("dest2", dest2);
        
        document.getDocumentCatalog().getCOSObject().setItem(COSName.DESTS, new PDDocumentNameDestinationDictionary(destDict));

        List<PDDocument> split = new Splitter().split(document);
        assertEquals(3, split.size());

        for (int i = 0; i < split.size(); i++)
        {
            PDDocument splitDocument = split.get(i);
            PDDocumentNameDestinationDictionary nameDestinationDictionary = splitDocument.getDocumentCatalog().getDests();
            assertNotNull(nameDestinationDictionary, "split document " + i + " should have a dests dictionary");

            // only the destination pointing to this page should be present
            assertEquals(1, nameDestinationDictionary.getCOSObject().size());

            String expectedName = "dest" + i;
            PDDestination copied = nameDestinationDictionary.getDestination(expectedName);
            assertTrue(copied instanceof PDPageFitDestination);
            // the destination must point to the imported page of the split document
            PDPage importedPage = ((PDPageFitDestination) copied).getPage();
            assertSame(splitDocument.getPage(0).getCOSObject(), importedPage.getCOSObject());
        }
    }

    // Start Claude Sonnet 5.5 generated tests

    /**
     * Links must be fixed per split document: a link to a page in the same split document points to
     * the imported page, a link to a page of another split document has no page.
     */
    @Test
    void testSplitFixesLinkDestinationsPerDocument() throws IOException
    {
        try (PDDocument document = new PDDocument())
        {
            PDPage[] pages = new PDPage[4];
            for (int i = 0; i < pages.length; ++i)
            {
                pages[i] = new PDPage();
                document.addPage(pages[i]);
            }
            addLink(pages[0], pages[1]); // same split document
            addLink(pages[0], pages[2]); // other split document
            addLink(pages[2], pages[3]); // same split document

            Splitter splitter = new Splitter();
            splitter.setSplitAtPage(2);
            List<PDDocument> split = splitter.split(document);
            try
            {
                List<PDAnnotation> annotations0 = split.get(0).getPage(0).getAnnotations();
                assertEquals(2, annotations0.size());
                PDPageDestination inside0
                        = (PDPageDestination) ((PDAnnotationLink) annotations0.get(0)).getDestination();
                PDPageDestination outside0
                        = (PDPageDestination) ((PDAnnotationLink) annotations0.get(1)).getDestination();
                assertEquals(1, split.get(0).getPages().indexOf(inside0.getPage()));
                assertNull(outside0.getPage());

                List<PDAnnotation> annotations1 = split.get(1).getPage(0).getAnnotations();
                assertEquals(1, annotations1.size());
                PDPageDestination inside1
                        = (PDPageDestination) ((PDAnnotationLink) annotations1.get(0)).getDestination();
                assertEquals(1, split.get(1).getPages().indexOf(inside1.getPage()));

            }
            finally
            {
                for (PDDocument dstDoc : split)
                {
                    dstDoc.close();
                }
            }
        }
    }

    private static void addLink(PDPage from, PDPage to) throws IOException
    {
        PDPageFitDestination destination = new PDPageFitDestination();
        destination.setPage(to);
        PDAnnotationLink link = new PDAnnotationLink();
        link.setDestination(destination);
        link.setRectangle(new PDRectangle(10, 600, 100, 100));
        List<PDAnnotation> annotations = new ArrayList<>(from.getAnnotations());
        annotations.add(link);
        from.setAnnotations(annotations);
    }

    @Test
    void testSplitStartPageBeyondLastPage() throws IOException
    {
        try (PDDocument document = new PDDocument())
        {
            document.addPage(new PDPage());
            Splitter splitter = new Splitter();
            splitter.setStartPage(5);
            assertTrue(splitter.split(document).isEmpty());
        }
    }

    /**
     * PDFBOX-6283: /IRT of a reply must point to the cloned annotation, and must be removed if the
     * target isn't on the same page.
     * <p>
     * By Claude Sonnet 5.6
     *
     * @throws IOException
     */
    @Test
    void testSplitInReplyTo() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page1 = new PDPage();
            PDPage page2 = new PDPage();
            doc.addPage(page1);
            doc.addPage(page2);
            PDAnnotationText comment = createTextAnnotation("comment on page 1", 700);
            PDAnnotationText reply = createTextAnnotation("reply on page 1", 650);
            reply.setInReplyTo(comment);
            // invalid: a reply must be on the same page as the annotation it replies to
            PDAnnotationText otherPageReply = createTextAnnotation("reply on page 2", 700);
            otherPageReply.setInReplyTo(comment);
            // the reply comes first, so that its target hasn't been cloned yet when it is processed
            page1.setAnnotations(Arrays.asList(reply, comment));
            page2.setAnnotations(Collections.singletonList(otherPageReply));

            List<PDDocument> splitResult = new Splitter().split(doc);
            assertEquals(2, splitResult.size());

            List<PDAnnotation> annotations1 = splitResult.get(0).getPage(0).getAnnotations();
            assertEquals(2, annotations1.size());
            assertNotSame(comment.getCOSObject(), annotations1.get(1).getCOSObject());
            assertSame(annotations1.get(1).getCOSObject(),
                    annotations1.get(0).getCOSObject().getDictionaryObject(COSName.IRT));

            List<PDAnnotation> annotations2 = splitResult.get(1).getPage(0).getAnnotations();
            assertEquals(1, annotations2.size());
            assertFalse(annotations2.get(0).getCOSObject().containsKey(COSName.IRT));

            // the source document must not be changed
            assertSame(comment.getCOSObject(), reply.getCOSObject().getDictionaryObject(COSName.IRT));
            assertSame(comment.getCOSObject(),
                    otherPageReply.getCOSObject().getDictionaryObject(COSName.IRT));

            for (PDDocument splitDoc : splitResult)
            {
                splitDoc.close();
            }
        }
    }

    private static PDAnnotationText createTextAnnotation(String contents, float y)
    {
        PDAnnotationText annotation = new PDAnnotationText();
        annotation.setContents(contents);
        annotation.setRectangle(new PDRectangle(50, y, 20, 20));
        return annotation;
    }

    /**
     * All documents created so far must be closed when splitting fails, and the original exception
     * must reach the caller.
     */
    @Test
    void testSplitClosesCreatedDocumentsOnFailure() throws IOException
    {
        List<PDDocument> created = new ArrayList<>();
        Splitter splitter = new Splitter()
        {
            @Override
            protected PDDocument createNewDocument() throws IOException
            {
                if (created.size() == 2)
                {
                    throw new IOException("simulated failure");
                }
                PDDocument newDocument = super.createNewDocument();
                created.add(newDocument);
                return newDocument;
            }
        };
        try (PDDocument source = new PDDocument())
        {
            for (int i = 0; i < 3; ++i)
            {
                source.addPage(new PDPage());
            }
            IOException ex = assertThrows(IOException.class, () -> splitter.split(source));
            assertEquals("simulated failure", ex.getMessage());
        }
        assertEquals(2, created.size());
        for (PDDocument newDocument : created)
        {
            assertTrue(newDocument.getDocument().isClosed());
        }
    }

    @Test
    void testSplitterCanBeReused() throws IOException
    {
        Splitter splitter = new Splitter();
        for (int pageCount : new int[] { 3, 2 })
        {
            try (PDDocument source = new PDDocument())
            {
                for (int i = 0; i < pageCount; ++i)
                {
                    source.addPage(new PDPage());
                }
                List<PDDocument> split = splitter.split(source);
                assertEquals(pageCount, split.size());
                for (PDDocument dstDoc : split)
                {
                    assertEquals(1, dstDoc.getNumberOfPages());
                    dstDoc.close();
                }
            }
        }
    }
    
    // End Claude Sonnet 5.5 generated tests

    /**
     * A structure tree with 18 levels of arrays, each containing the array of the next level twice,
     * and 18 levels of structure elements, each with the structure element of the next level twice
     * in its /K array. The structure elements belong to the second page only. Shared arrays and
     * structure elements which aren't part of a split document must not be cloned again for each
     * reference.
     *
     * @throws IOException
     */
    @Test
    void testSplitWithSharedStructureElements() throws IOException
    {
        assumeTrue(ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean);
        com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assumeTrue(threadBean.isThreadAllocatedMemorySupported());
        threadBean.setThreadAllocatedMemoryEnabled(true);
        // load and initialize the classes first
        splitSharedStructure(1);

        long threadId = Thread.currentThread().getId();
        long allocatedBefore = threadBean.getThreadAllocatedBytes(threadId);
        splitSharedStructure(18);
        long allocated = threadBean.getThreadAllocatedBytes(threadId) - allocatedBefore;
        assertTrue(allocated < 16 * 1024 * 1024, allocated + " bytes allocated");
    }

    private static void splitSharedStructure(int levels) throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            PDPage page1 = new PDPage();
            PDPage page2 = new PDPage();
            doc.addPage(page1);
            doc.addPage(page2);

            COSArray array = new COSArray();
            array.add(createStructureElement(COSName.P, page1, COSInteger.ZERO));
            for (int i = 0; i < levels; i++)
            {
                COSArray parent = new COSArray();
                parent.add(array);
                parent.add(array);
                array = parent;
            }

            COSDictionary element = createStructureElement(COSName.P, page2, COSInteger.ZERO);
            for (int i = 0; i < levels; i++)
            {
                COSArray kids = new COSArray();
                kids.add(element);
                kids.add(element);
                element = createStructureElement(COSName.getPDFName("Div"), null, kids);
            }

            COSArray k = new COSArray();
            k.add(array);
            k.add(element);
            PDStructureTreeRoot structureTreeRoot = new PDStructureTreeRoot();
            structureTreeRoot.setK(k);
            doc.getDocumentCatalog().setStructureTreeRoot(structureTreeRoot);

            List<PDDocument> splitResult = new Splitter().split(doc);
            assertEquals(2, splitResult.size());
            for (PDDocument splitDoc : splitResult)
            {
                splitDoc.close();
            }
        }
    }

    /**
     * PDFBOX-6283: GoTo actions of widget annotations. After splitting, a destination on the same
     * page must point to the new page, and a destination on another page must have its page removed.
     * <p>
     * For a manual check, open target/test-output/splitter-widgets.pdf and click on the buttons.
     * The split documents are saved next to it. They have no AcroForm, so depending on the viewer,
     * their buttons may not be clickable.
     * <p>
     * By Claude Sonnet 5.6, prompt: create a test. It should be a PDF with two pages, each page
     * with two widgets with an action, one that points to the page itself and one that points
     * to the other page. The test should verify that one of the actions destination gets nulled.
     * <br>
     * improve the test so that there is a visible text in the widget and that the two widgets are
     * at different locations so that the PDF can be viewed and tested by a human
     *
     * @throws IOException
     */
    @Test
    void testSplitWidgetGoToActions() throws IOException
    {
        TARGET_TEST_OUTPUT.mkdirs();
        File file = new File(TARGET_TEST_OUTPUT, "splitter-widgets.pdf");
        try (PDDocument doc = new PDDocument())
        {
            PDPage page1 = new PDPage();
            PDPage page2 = new PDPage();
            doc.addPage(page1);
            doc.addPage(page2);
            addPageTitle(doc, page1, "Page 1");
            addPageTitle(doc, page2, "Page 2");

            PDAcroForm acroForm = new PDAcroForm(doc);
            doc.getDocumentCatalog().setAcroForm(acroForm);
            // on each page, the upper button points to its own page, the lower one to the other one
            List<PDField> fields = new ArrayList<>();
            fields.add(createGoToButton(doc, acroForm, "p1self", page1, 650, page1,
                    "Go to this page (page 1)"));
            fields.add(createGoToButton(doc, acroForm, "p1other", page1, 580, page2,
                    "Go to the other page (page 2)"));
            fields.add(createGoToButton(doc, acroForm, "p2self", page2, 650, page2,
                    "Go to this page (page 2)"));
            fields.add(createGoToButton(doc, acroForm, "p2other", page2, 580, page1,
                    "Go to the other page (page 1)"));
            acroForm.setFields(fields);
            doc.save(file);
        }

        try (PDDocument doc = Loader.loadPDF(file))
        {
            List<PDDocument> splitResult = new Splitter().split(doc);
            assertEquals(2, splitResult.size());
            for (int i = 0; i < splitResult.size(); ++i)
            {
                PDDocument splitDoc = splitResult.get(i);
                try
                {
                    PDPage page = splitDoc.getPage(0);
                    List<PDAnnotation> annotations = page.getAnnotations();
                    assertEquals(2, annotations.size());
                    assertSame(page.getCOSObject(),
                            getGoToDestination(annotations.get(0)).getPage().getCOSObject());
                    assertNull(getGoToDestination(annotations.get(1)).getPage());
                    splitDoc.save(new File(TARGET_TEST_OUTPUT, "splitter-widgets-" + (i + 1) + ".pdf"));
                }
                finally
                {
                    splitDoc.close();
                }
            }
            // the source document must not be changed
            for (PDPage page : doc.getPages())
            {
                for (PDAnnotation annotation : page.getAnnotations())
                {
                    assertNotNull(getGoToDestination(annotation).getPage());
                }
            }
        }
    }

    private static void addPageTitle(PDDocument doc, PDPage page, String title) throws IOException
    {
        try (PDPageContentStream contentStream = new PDPageContentStream(doc, page))
        {
            contentStream.beginText();
            contentStream.setFont(new PDType1Font(FontName.HELVETICA_BOLD), 24);
            contentStream.newLineAtOffset(50, 720);
            contentStream.showText(title);
            contentStream.endText();
        }
    }

    // creates a push button (merged field and widget) with a GoTo action and a visible caption
    private static PDPushButton createGoToButton(PDDocument doc, PDAcroForm acroForm, String name,
            PDPage page, float y, PDPage target, String caption) throws IOException
    {
        PDPageDestination destination = new PDPageFitDestination();
        destination.setPage(target);
        PDActionGoTo action = new PDActionGoTo();
        action.setDestination(destination);

        PDRectangle rectangle = new PDRectangle(50, y, 250, 40);
        PDAppearanceStream appearanceStream = new PDAppearanceStream(doc);
        appearanceStream.setBBox(new PDRectangle(rectangle.getWidth(), rectangle.getHeight()));
        appearanceStream.setResources(new PDResources());
        try (PDPageContentStream contentStream = new PDPageContentStream(doc, appearanceStream))
        {
            contentStream.setNonStrokingColor(0.85f);
            contentStream.addRect(0.5f, 0.5f, rectangle.getWidth() - 1, rectangle.getHeight() - 1);
            contentStream.fillAndStroke();
            contentStream.setNonStrokingColor(0f);
            contentStream.beginText();
            contentStream.setFont(new PDType1Font(FontName.HELVETICA), 14);
            contentStream.newLineAtOffset(12, 15);
            contentStream.showText(caption);
            contentStream.endText();
        }
        PDAppearanceDictionary appearance = new PDAppearanceDictionary();
        appearance.setNormalAppearance(appearanceStream);

        PDPushButton button = new PDPushButton(acroForm);
        button.setPartialName(name);
        PDAnnotationWidget widget = button.getWidgets().get(0);
        widget.setRectangle(rectangle);
        widget.setAppearance(appearance);
        widget.setAction(action);
        widget.setPrinted(true);
        widget.setPage(page);
        page.getAnnotations().add(widget);
        return button;
    }

    /**
     * PDFBOX-6395: Resources shared by the split documents must not be modified when these are saved
     * with encryption.
     *
     * @throws IOException if there is an error creating, splitting or reading the documents
     */
    @Test
    void testSplitSharedResourcesWithEncryption() throws IOException
    {
        COSName name = COSName.getPDFName("Shared");
        COSName stringKey = COSName.getPDFName("TestString");
        byte[] data = "0 0 100 100 re f".getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream source = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument())
        {
            PDFormXObject form = new PDFormXObject(doc);
            form.setResources(new PDResources());
            form.setBBox(new PDRectangle(100, 100));
            form.getCOSObject().setString(stringKey, "shared string");
            try (OutputStream os = form.getCOSObject().createOutputStream(COSName.FLATE_DECODE))
            {
                os.write(data);
            }
            for (int i = 0; i < 3; ++i)
            {
                PDPage page = new PDPage();
                page.setResources(new PDResources());
                page.getResources().put(name, form);
                doc.addPage(page);
            }
            protect(doc);
            doc.save(source);
        }

        try (PDDocument srcDoc = Loader.loadPDF(source.toByteArray(), "owner"))
        {
            List<PDDocument> splitResult = new Splitter().split(srcDoc);
            assertEquals(3, splitResult.size());
            List<byte[]> parts = new ArrayList<>();
            for (PDDocument dstDoc : splitResult)
            {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                protect(dstDoc);
                dstDoc.save(baos);
                parts.add(baos.toByteArray());
            }
            for (PDDocument dstDoc : splitResult)
            {
                dstDoc.close();
            }
            for (byte[] part : parts)
            {
                try (PDDocument dstDoc = Loader.loadPDF(part, "user"))
                {
                    assertTrue(dstDoc.isEncrypted());
                    checkSharedForm(dstDoc.getPage(0), name, stringKey, data);
                }
            }
            // the source is unchanged
            checkSharedForm(srcDoc.getPage(0), name, stringKey, data);
        }
    }

    private static void protect(PDDocument doc) throws IOException
    {
        StandardProtectionPolicy policy =
                new StandardProtectionPolicy("owner", "user", new AccessPermission());
        policy.setEncryptionKeyLength(256);
        doc.protect(policy);
    }

    private static void checkSharedForm(PDPage page, COSName name, COSName stringKey, byte[] data)
            throws IOException
    {
        COSStream stream = ((PDFormXObject) page.getResources().getXObject(name)).getCOSObject();
        assertEquals("shared string", stream.getString(stringKey));
        try (InputStream is = stream.createInputStream())
        {
            assertArrayEquals(data, IOUtils.toByteArray(is));
        }
    }

    private static PDPageDestination getGoToDestination(PDAnnotation annotation) throws IOException
    {
        PDActionGoTo action = (PDActionGoTo) ((PDAnnotationWidget) annotation).getAction();
        return (PDPageDestination) action.getDestination();
    }

    private static COSDictionary createStructureElement(COSName type, PDPage page, COSBase kids)
    {
        COSDictionary element = new COSDictionary();
        element.setItem(COSName.TYPE, COSName.getPDFName("StructElem"));
        element.setItem(COSName.S, type);
        if (page != null)
        {
            element.setItem(COSName.PG, page);
        }
        element.setItem(COSName.K, kids);
        return element;
    }
}
