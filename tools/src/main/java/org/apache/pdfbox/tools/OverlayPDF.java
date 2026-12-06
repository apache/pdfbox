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
import java.io.PrintStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.Overlay;
import org.apache.pdfbox.multipdf.Overlay.Position;
import org.apache.pdfbox.pdmodel.PDDocument;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * 
 * Adds an overlay to an existing PDF document.
 *  
 * Based on code contributed by Balazs Jerk. 
 * 
 */
@Command(name = "overlay", header = "Adds an overlay to a PDF document", versionProvider = Version.class, mixinStandardHelpOptions = true)
public final class OverlayPDF implements Callable<Integer>
{
    // Expected for CLI app to write to System.out/System.err
    @SuppressWarnings("squid:S106")
    private final PrintStream SYSERR;

    @Option(names = "-odd", description = "overlay file used for odd pages")
    private File oddPageOverlay;

    @Option(names = "-even", description = "overlay file used for even pages")
    private File evenPageOverlay;

    @Option(names = "-first", description = "overlay file used for the first page")
    private File firstPageOverlay;

    @Option(names = "-last", description = "overlay file used for the last page")
    private File lastPageOverlay;

    @Option(names = "-useAllPages", description = "overlay file used for overlay, all pages are used by simply repeating them")
    private File useAllPages;

    @Option(names = "-adjustRotation", description = "adjust rotation for rotated source pages (applies only if default overlay file is used)")
    private boolean adjustRotation = false;

    @Option(names = "-page", description = "overlay file used for the given page number, may occur more than once")    
    Map<Integer, String> specificPageOverlayFile = new HashMap<>();

    @Option(names = {"-default"}, description = "the default overlay file")
    private File defaultOverlay;

    @Option(names = "-position", description = "where to put the overlay file: FOREGROUND or BACKGROUND (default: ${DEFAULT-VALUE})")    
    private Position position = Position.BACKGROUND;

    @Option(names = "-password", description = "the password to decrypt the documents.", arity = "0..1", interactive = true)
    private String password;

    @Option(names = "-ownerPassword", description = "the owner password of the documents, which the output keeps as owner password.", arity = "0..1", interactive = true)
    private String ownerPassword;

    @Option(names = {"-i", "--input"}, description = "the PDF input file", required = true)
    private File infile;

    @Option(names = {"-o", "--output"}, description = "the PDF output file", required = true)
    private File outfile;

    /**
     * Constructor.
     */
    public OverlayPDF()
    {
        SYSERR = System.err;
    }

    /**
     * This will overlay a document and write out the results.
     *
     * @param args command line arguments
     */
    public static void main(final String[] args)
    {
        // suppress the Dock icon on OS X
        System.setProperty("apple.awt.UIElement", "true");

        int exitCode = new CommandLine(new OverlayPDF()).execute(args);
        System.exit(exitCode);
    }


    @Override
    public Integer call()
    {
        int retcode = 0;

        Overlay overlayer = new Overlay();
        overlayer.setOverlayPosition(position);
        overlayer.setAdjustRotation(adjustRotation);

        OutputEncryption encryption = new OutputEncryption(password, ownerPassword);
        // the input document comes first, the overlay documents follow
        Map<PDDocument, File> documents = new LinkedHashMap<>();
        try
        {
            PDDocument input = loadPDF(infile, documents);
            overlayer.setInputPDF(input);
            if (firstPageOverlay != null)
            {
                overlayer.setFirstPageOverlayPDF(loadPDF(firstPageOverlay, documents));
            }
            if (lastPageOverlay != null)
            {
                overlayer.setLastPageOverlayPDF(loadPDF(lastPageOverlay, documents));
            }
            if (oddPageOverlay != null)
            {
                overlayer.setOddPageOverlayPDF(loadPDF(oddPageOverlay, documents));
            }
            if (evenPageOverlay != null)
            {
                overlayer.setEvenPageOverlayPDF(loadPDF(evenPageOverlay, documents));
            }
            if (useAllPages != null)
            {
                overlayer.setAllPagesOverlayPDF(loadPDF(useAllPages, documents));
            }
            if (defaultOverlay != null)
            {
                overlayer.setDefaultOverlayPDF(loadPDF(defaultOverlay, documents));
            }
            Map<Integer, PDDocument> specificPageOverlays = new HashMap<>();
            Map<String, PDDocument> specificPageDocuments = new HashMap<>();
            for (Map.Entry<Integer, String> e : specificPageOverlayFile.entrySet())
            {
                PDDocument doc = specificPageDocuments.get(e.getValue());
                if (doc == null)
                {
                    doc = loadPDF(new File(e.getValue()), documents);
                    specificPageDocuments.put(e.getValue(), doc);
                }
                specificPageOverlays.put(e.getKey(), doc);
            }

            for (Map.Entry<PDDocument, File> e : documents.entrySet())
            {
                PDDocument doc = e.getKey();
                if (ownerPassword != null && !OutputEncryption.isOwner(doc))
                {
                    SYSERR.println("Error: The owner password is not correct for " + e.getValue());
                    return 1;
                }
                if (doc == input && !doc.getCurrentAccessPermission().canModify())
                {
                    SYSERR.println("You do not have permission to modify " + e.getValue());
                    return 1;
                }
                if (doc != input && !doc.getCurrentAccessPermission().canExtractContent())
                {
                    SYSERR.println("You do not have permission to use " + e.getValue()
                            + " as overlay");
                    return 1;
                }
                encryption.addInput(doc);
            }

            PDDocument result = overlayer.overlayDocuments(specificPageOverlays);
            encryption.apply(result, SYSERR);
            result.save(outfile);
        }
        catch (IOException ioe)
        {
            SYSERR.println( "Error adding overlay(s) to PDF [" + ioe.getClass().getSimpleName() + "]: " + ioe.getMessage());
            return 4;
        }
        finally
        {
            // close the input files AFTER saving the resulting file as some 
            // streams are shared among the input and the output files
            for (PDDocument doc : documents.keySet())
            {
                try
                {
                    doc.close();
                }
                catch (IOException ioe)
                {
                    SYSERR.println( "Error adding overlay(s) to PDF [" + ioe.getClass().getSimpleName() + "]: " + ioe.getMessage());
                    retcode = 4;
                }
            }
        }

        return retcode;
    }

    private PDDocument loadPDF(File file, Map<PDDocument, File> documents) throws IOException
    {
        PDDocument document = Loader.loadPDF(file,
                ownerPassword != null ? ownerPassword : password);
        documents.put(document, file);
        return document;
    }
}
