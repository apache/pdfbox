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

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentCatalog;
import org.apache.pdfbox.pdmodel.fdf.FDFDocument;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;


/**
 * This example will take a PDF document and fill the fields with data from the
 * XFDF fields.
 *
 * @author Ben Litchfield
 */
public class ImportXFDF
{
    @SuppressWarnings({"squid:S2068"})
    private static final String PASSWORD = "-password";
    @SuppressWarnings({"squid:S2068"})
    private static final String OWNER_PASSWORD = "-ownerPassword";

    private String password = "";
    private String ownerPassword = null;

    /**
     * Creates a new instance of ImportFDF.
     */
    public ImportXFDF()
    {
    }

    /**
     * This will takes the values from the fdf document and import them into the
     * PDF document.
     *
     * @param pdfDocument The document to put the fdf data into.
     * @param fdfDocument The FDF document to get the data from.
     *
     * @throws IOException If there is an error setting the data in the field.
     */
    public void importFDF( PDDocument pdfDocument, FDFDocument fdfDocument ) throws IOException
    {
        PDDocumentCatalog docCatalog = pdfDocument.getDocumentCatalog();
        PDAcroForm acroForm = docCatalog.getAcroForm();
        if (acroForm == null)
        {
            System.err.println("Error: This PDF does not contain a form.");
            System.exit(1);
        }
        acroForm.setCacheFields( true );
        acroForm.importFDF( fdfDocument );
    }

    /**
     * This will import an fdf document and write out another pdf.
     * <br>
     * see usage() for commandline
     *
     * @param args command line arguments
     *
     * @throws IOException If there is an error importing the FDF document.
     */
    public static void main(String[] args) throws IOException
    {
        // suppress the Dock icon on OS X
        System.setProperty("apple.awt.UIElement", "true");

        ImportXFDF importer = new ImportXFDF();
        importer.importXFDF( args );
    }

    private void importXFDF( String[] args ) throws IOException
    {
        PDDocument pdf = null;
        FDFDocument fdf = null;

        try
        {
            args = parsePasswords(args);
            if( args.length != 3 )
            {
                usage();
            }
            else
            {
                ImportFDF importer = new ImportFDF();
                pdf = PDDocument.load( new File(args[0]),
                        ownerPassword != null ? ownerPassword : password );
                checkPermission( pdf );
                OutputEncryption encryption = new OutputEncryption(password, ownerPassword);
                encryption.addInput(pdf);
                fdf = FDFDocument.loadXFDF( args[1] );

                importer.importFDF( pdf, fdf );
                encryption.apply(pdf, System.err);
                pdf.save( args[2] );
            }
        }
        finally
        {
            close( fdf );
            close( pdf );
        }
    }

    /**
     * Removes the password options from the command-line arguments.
     *
     * @param args the command-line arguments
     * @return the remaining arguments
     */
    private String[] parsePasswords(String[] args)
    {
        List<String> remaining = new ArrayList<String>();
        for (int i = 0; i < args.length; i++)
        {
            if (args[i].equals(PASSWORD))
            {
                i++;
                if (i >= args.length)
                {
                    usage();
                }
                password = args[i];
            }
            else if (args[i].equals(OWNER_PASSWORD))
            {
                i++;
                if (i >= args.length)
                {
                    usage();
                }
                ownerPassword = args[i];
            }
            else
            {
                remaining.add(args[i]);
            }
        }
        return remaining.toArray(new String[remaining.size()]);
    }

    private void checkPermission(PDDocument pdf) throws IOException
    {
        if (ownerPassword != null && !OutputEncryption.isOwner(pdf))
        {
            throw new IOException("Error: The owner password is not correct.");
        }
        if (!pdf.getCurrentAccessPermission().canFillInForm())
        {
            throw new IOException("You do not have permission to fill in the form");
        }
    }

    /**
     * This will print out a message telling how to use this example.
     */
    private static void usage()
    {
        System.err.println( "usage: org.apache.pdfbox.tools.ImportXFDF [options] <pdf-file> <fdf-file> <output-file>\n"
                + "\nOptions:\n"
                + "  -password <password>      : Password to decrypt the document\n"
                + "  -ownerPassword <password> : Owner password of the document, which the output"
                + " keeps as owner password" );
        System.exit(1);
    }

    /**
     * Close the document.
     *
     * @param doc The doc to close.
     *
     * @throws IOException If there is an error closing the document.
     */
    public void close( FDFDocument doc ) throws IOException
    {
        if( doc != null )
        {
            doc.close();
        }
    }

    /**
     * Close the document.
     *
     * @param doc The doc to close.
     *
     * @throws IOException If there is an error closing the document.
     */
    public void close( PDDocument doc ) throws IOException
    {
        if( doc != null )
        {
            doc.close();
        }
    }
}
