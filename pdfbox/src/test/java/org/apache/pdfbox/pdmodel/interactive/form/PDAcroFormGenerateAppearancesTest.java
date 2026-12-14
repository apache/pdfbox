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

package org.apache.pdfbox.pdmodel.interactive.form;

import static org.junit.Assert.assertFalse;

import java.io.File;
import java.io.IOException;

import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentCatalog;
import org.junit.Test;

public class PDAcroFormGenerateAppearancesTest {

    /**
     * PDFBOX-5041 Missing font descriptor
     * 
     * @throws IOException
     */
    @Test
    public void test5041MissingFontDescriptor() throws IOException
    {

        File sourceFile = new File("target/pdfs", "PDFBOX-5041-REDHAT-1301016-0.pdf");

        PDDocument testPdf = null;
        try
        {
            testPdf = PDDocument.load(sourceFile);
            PDDocumentCatalog catalog = testPdf.getDocumentCatalog();
            boolean thrown = false;
            try
            {
                catalog.getAcroForm();
            }
            catch (Exception e)
            {
                thrown = true;                
            }
            assertFalse("There shall be no exception when getting the AcroForm", thrown);
        }
        finally
        {
            IOUtils.closeQuietly(testPdf);
        }
    }

    /**
     * PDFBOX-4086 Character missing for encoding
     * @throws IOException
     */
    @Test
    public void test4086CharNotEncodable() throws IOException
    {

        File sourceFile = new File("target/pdfs", "PDFBOX-4086-AML1.pdf");

        PDDocument testPdf = null;
        try
        {
            testPdf = PDDocument.load(sourceFile);
            PDDocumentCatalog catalog = testPdf.getDocumentCatalog();
            boolean thrown = false;
            try
            {
                catalog.getAcroForm();
            }
            catch (Exception e)
            {
                thrown = true;                
            }
            assertFalse("There shall be no exception when getting the AcroForm", thrown);
        }
        finally
        {
            IOUtils.closeQuietly(testPdf);
        }
    }

    /**
     * PDFBOX-5043 PaperMetaData
     * @throws IOException
     */
    @Test
    public void test5043PaperMetaData() throws IOException
    {
        File sourceFile = new File("target/pdfs", "PDFBOX-5043-PDFBOX-3891-5.pdf");

        PDDocument testPdf = null;
        try
        {
            testPdf = PDDocument.load(sourceFile);
            PDDocumentCatalog catalog = testPdf.getDocumentCatalog();
            boolean thrown = false;
            try
            {
                catalog.getAcroForm();
            }
            catch (Exception e)
            {
                thrown = true;                
            }
            assertFalse("There shall be no exception when getting the AcroForm", thrown);
        }
        finally
        {
            IOUtils.closeQuietly(testPdf);
        }
    }    

}
