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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.multipdf.Overlay;
import org.apache.pdfbox.multipdf.Overlay.Position;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * 
 * Adds an overlay to an existing PDF document.
 *  
 * Based on code contributed by Balazs Jerk. 
 * 
 */
public final class OverlayPDF 
{
    private static final Log LOG = LogFactory.getLog(OverlayPDF.class);

    // Command line options
    private static final String POSITION = "-position";
    private static final String ODD = "-odd";
    private static final String EVEN = "-even";
    private static final String FIRST = "-first";
    private static final String LAST = "-last";
    private static final String PAGE = "-page";
    private static final String USEALLPAGES = "-useAllPages";
    private static final String ADJUSTROTATION = "-adjustRotation";
    @SuppressWarnings({"squid:S2068"})
    private static final String PASSWORD = "-password";
    @SuppressWarnings({"squid:S2068"})
    private static final String OWNER_PASSWORD = "-ownerPassword";

    private OverlayPDF()
    {
    }    
    
    /**
     * This will overlay a document and write out the results.
     *
     * @param args command line arguments
     * @throws IOException if something went wrong
     */
    public static void main(final String[] args) throws IOException
    {
        // suppress the Dock icon on OS X
        System.setProperty("apple.awt.UIElement", "true");

        String outputFilename = null;
        String inputFile = null;
        String defaultOverlay = null;
        String oddPageOverlay = null;
        String evenPageOverlay = null;
        String firstPageOverlay = null;
        String lastPageOverlay = null;
        String allPagesOverlay = null;
        String password = "";
        String ownerPassword = null;
        Overlay overlayer = new Overlay();
        Map<Integer, String> specificPageOverlayFile = new HashMap<Integer, String>();
        // input arguments
        for (int i = 0; i < args.length; i++) 
        {
            String arg = args[i].trim();
            if (i == 0) 
            {
                inputFile = arg;
            } 
            else if (i == (args.length - 1)) 
            {
                outputFilename = arg;
            } 
            else if (arg.equals(POSITION) && ((i + 1) < args.length)) 
            {
                if (Position.FOREGROUND.toString().equalsIgnoreCase(args[i + 1].trim())) 
                {
                    overlayer.setOverlayPosition(Position.FOREGROUND);
                }
                else if (Position.BACKGROUND.toString().equalsIgnoreCase(args[i + 1].trim())) 
                {
                    overlayer.setOverlayPosition(Position.BACKGROUND);
                }
                else
                {
                    usage();
                }
                i += 1;
            } 
            else if (arg.equals(ODD) && ((i + 1) < args.length)) 
            {
                oddPageOverlay = args[i + 1].trim();
                i += 1;
            } 
            else if (arg.equals(EVEN) && ((i + 1) < args.length)) 
            {
                evenPageOverlay = args[i + 1].trim();
                i += 1;
            } 
            else if (arg.equals(FIRST) && ((i + 1) < args.length)) 
            {
                firstPageOverlay = args[i + 1].trim();
                i += 1;
            } 
            else if (arg.equals(LAST) && ((i + 1) < args.length)) 
            {
                lastPageOverlay = args[i + 1].trim();
                i += 1;
            } 
            else if (arg.equals(USEALLPAGES) && ((i + 1) < args.length)) 
            {
                allPagesOverlay = args[i + 1].trim();
                i += 1;
            } 
            else if (arg.equals(PAGE) && ((i + 2) < args.length) && (isInteger(args[i + 1].trim()))) 
            {
                specificPageOverlayFile.put(Integer.parseInt(args[i + 1].trim()), args[i + 2].trim());
                i += 2;
            } 
            else if (arg.equals(ADJUSTROTATION))
            {
                overlayer.setAdjustRotation(true);
            }
            else if (arg.equals(PASSWORD) && ((i + 1) < args.length))
            {
                password = args[i + 1];
                i += 1;
            }
            else if (arg.equals(OWNER_PASSWORD) && ((i + 1) < args.length))
            {
                ownerPassword = args[i + 1];
                i += 1;
            }
            else if (defaultOverlay == null) 
            {
                defaultOverlay = arg;
            }
            else 
            {
                usage();
            }
        }
        
        if (inputFile == null || outputFilename == null) 
        {
            usage();
        }

        String loadPassword = ownerPassword != null ? ownerPassword : password;
        OutputEncryption encryption = new OutputEncryption(password, ownerPassword);
        // the input document comes first, the overlay documents follow
        Map<PDDocument, String> documents = new LinkedHashMap<PDDocument, String>();
        try
        {
            PDDocument input = loadPDF(inputFile, loadPassword, documents);
            overlayer.setInputPDF(input);
            if (firstPageOverlay != null)
            {
                overlayer.setFirstPageOverlayPDF(loadPDF(firstPageOverlay, loadPassword, documents));
            }
            if (lastPageOverlay != null)
            {
                overlayer.setLastPageOverlayPDF(loadPDF(lastPageOverlay, loadPassword, documents));
            }
            if (oddPageOverlay != null)
            {
                overlayer.setOddPageOverlayPDF(loadPDF(oddPageOverlay, loadPassword, documents));
            }
            if (evenPageOverlay != null)
            {
                overlayer.setEvenPageOverlayPDF(loadPDF(evenPageOverlay, loadPassword, documents));
            }
            if (allPagesOverlay != null)
            {
                overlayer.setAllPagesOverlayPDF(loadPDF(allPagesOverlay, loadPassword, documents));
            }
            if (defaultOverlay != null)
            {
                overlayer.setDefaultOverlayPDF(loadPDF(defaultOverlay, loadPassword, documents));
            }
            Map<Integer, PDDocument> specificPageOverlays = new HashMap<Integer, PDDocument>();
            Map<String, PDDocument> specificPageDocuments = new HashMap<String, PDDocument>();
            for (Map.Entry<Integer, String> e : specificPageOverlayFile.entrySet())
            {
                PDDocument doc = specificPageDocuments.get(e.getValue());
                if (doc == null)
                {
                    doc = loadPDF(e.getValue(), loadPassword, documents);
                    specificPageDocuments.put(e.getValue(), doc);
                }
                specificPageOverlays.put(e.getKey(), doc);
            }

            for (Map.Entry<PDDocument, String> e : documents.entrySet())
            {
                PDDocument doc = e.getKey();
                if (ownerPassword != null && !OutputEncryption.isOwner(doc))
                {
                    throw new IOException("Error: The owner password is not correct for "
                            + e.getValue());
                }
                if (doc == input && !doc.getCurrentAccessPermission().canModify())
                {
                    throw new IOException("You do not have permission to modify " + e.getValue());
                }
                if (doc != input && !doc.getCurrentAccessPermission().canExtractContent())
                {
                    throw new IOException("You do not have permission to use " + e.getValue()
                            + " as overlay");
                }
                encryption.addInput(doc);
            }

            PDDocument result = overlayer.overlayDocuments(specificPageOverlays);
            encryption.apply(result, System.err);
            result.save(outputFilename);
        } 
        catch (IOException e) 
        {
            LOG.error("Overlay failed: " + e.getMessage(), e);
            throw e;
        }
        finally
        {
            // close the input files AFTER saving the resulting file as some 
            // streams are shared among the input and the output files
            for (PDDocument doc : documents.keySet())
            {
                IOUtils.closeQuietly(doc);
            }
        }
    }

    private static PDDocument loadPDF(String file, String password,
            Map<PDDocument, String> documents) throws IOException
    {
        PDDocument document = PDDocument.load(new File(file), password);
        documents.put(document, file);
        return document;
    }

    private static void usage()
    {
        String message = "Usage: java -jar pdfbox-app-x.y.z.jar OverlayPDF <inputfile> [options] <outputfile>\n"
                + "\nOptions:\n"
                + "  <inputfile>                                  : input file\n"
                + "  <defaultOverlay.pdf>                         : default overlay file\n"
                + "  -odd <oddPageOverlay.pdf>                    : overlay file used for odd pages\n"
                + "  -even <evenPageOverlay.pdf>                  : overlay file used for even pages\n"
                + "  -first <firstPageOverlay.pdf>                : overlay file used for the first page\n"
                + "  -last <lastPageOverlay.pdf>                  : overlay file used for the last page\n"
                + "  -useAllPages <allPagesOverlay.pdf>           : overlay file used for overlay, all pages"
                + " are used by simply repeating them\n"
                + "  -page <pageNumber> <specificPageOverlay.pdf> : overlay file used for "
                + "the given page number, may occur more than once\n"
                + "  -position foreground|background              : where to put the overlay "
                + "file: foreground or background\n"
                + "  -password <password>                         : password to decrypt the documents\n"
                + "  -ownerPassword <password>                    : owner password of the documents,"
                + " which the output keeps as owner password\n"
                + "  <outputfile>                                 : output file";

        System.err.println(message);
        System.exit( 1 );
    }

    private static boolean isInteger(String str) 
    {
        try 
        {
            Integer.parseInt(str);
        } 
        catch (NumberFormatException nfe) 
        {
            return false;
        }
        return true;
    }

}
