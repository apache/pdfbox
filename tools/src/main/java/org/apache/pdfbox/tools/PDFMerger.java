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

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * This is the main program that will take a list of pdf documents and merge them,
 * saving the result in a new document.
 *
 * @author Ben Litchfield
 */
public final class PDFMerger
{
    @SuppressWarnings({"squid:S2068"})
    private static final String PASSWORD = "-password";
    @SuppressWarnings({"squid:S2068"})
    private static final String OWNER_PASSWORD = "-ownerPassword";

    private String password = "";
    private String ownerPassword = null;

    
    private PDFMerger()
    {
    }
    /**
     * Infamous main method.
     *
     * @param args Command line arguments, should be at least 3.
     *
     * @throws IOException If there is an error parsing the document.
     */
    public static void main( String[] args ) throws IOException
    {
        // suppress the Dock icon on OS X
        System.setProperty("apple.awt.UIElement", "true");

        PDFMerger merge = new PDFMerger();
        merge.merge( args );
    }

    private void merge( String[] args ) throws IOException
    {
        String[] files = parsePasswords(args);
        if (files.length < 3)
        {
            usage();
        }

        PDFMergerUtility merger = new PDFMergerUtility();
        OutputEncryption encryption = new OutputEncryption(password, ownerPassword);
        PDDocument destination = new PDDocument(MemoryUsageSetting.setupMainMemoryOnly());
        try
        {
            for (int i = 0; i < files.length - 1; i++)
            {
                String sourceFileName = files[i];
                PDDocument source = PDDocument.load(new File(sourceFileName),
                        ownerPassword != null ? ownerPassword : password);
                try
                {
                    if (ownerPassword != null && !OutputEncryption.isOwner(source))
                    {
                        throw new IOException("Error: The owner password is not correct for "
                                + sourceFileName);
                    }
                    if (!source.getCurrentAccessPermission().canAssembleDocument())
                    {
                        throw new IOException("You do not have permission to merge "
                                + sourceFileName);
                    }
                    encryption.addInput(source);
                    merger.appendDocument(destination, source);
                }
                finally
                {
                    source.close();
                }
            }
            encryption.apply(destination, System.err);
            destination.save(files[files.length - 1]);
        }
        finally
        {
            destination.close();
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

    /**
     * This will print the usage requirements and exit.
     */
    private static void usage()
    {
        String message = "Usage: java -jar pdfbox-app-x.y.z.jar PDFMerger "
                + "[options] <inputfiles 2..n> <outputfile>\n"
                + "\nOptions:\n"
                + "  -password <password>      : Password to decrypt the documents\n"
                + "  -ownerPassword <password> : Owner password of the documents, which the output"
                + " keeps as owner password\n"
                + "  <inputfiles 2..n> : 2 or more source PDF documents to merge\n"
                + "  <outputfile>      : The PDF document to save the merged documents to\n";
        
        System.err.println(message);
        System.exit(1);
    }
}
