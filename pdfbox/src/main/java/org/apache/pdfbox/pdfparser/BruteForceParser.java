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

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import java.util.stream.Collectors;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSDocument;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdfparser.XrefTrailerResolver.XRefType;
import org.apache.pdfbox.pdmodel.encryption.ProtectionPolicy;
import org.apache.pdfbox.pdmodel.encryption.SecurityHandler;

/**
 * Brute force parser to be used as last resort if a malformed pdf can't be read.
 */
public class BruteForceParser
{
    private static final char[] XREF_TABLE = { 'x', 'r', 'e', 'f' };
    private static final char[] XREF_STREAM = { '/', 'X', 'R', 'e', 'f' };

    private static final long MINIMUM_SEARCH_OFFSET = 6;

    /**
     * EOF-marker.
     */
    private static final char[] EOF_MARKER = { '%', '%', 'E', 'O', 'F' };
    /**
     * obj-marker.
     */
    private static final char[] OBJ_MARKER = { 'o', 'b', 'j' };

    /**
     * trailer-marker.
     */
    private static final char[] TRAILER_MARKER = { 't', 'r', 'a', 'i', 'l', 'e', 'r' };

    /**
     * ObjStream-marker.
     */
    private static final char[] OBJ_STREAM = { '/', 'O', 'b', 'j', 'S', 't', 'm' };

    private static final Logger LOG = LogManager.getLogger(BruteForceParser.class);

    /**
     * Contains all found objects of a brute force search.
     */
    private final Map<COSObjectKey, Long> bfSearchCOSObjectKeyOffsets = new HashMap<>();

    /**
     * Contains the offsets of all xref tables and streams found by a brute force search. The file
     * is searched only once, an offset is removed when it was used to fix a reference.
     */
    private List<Long> bfSearchXRefTablesOffsets = null;
    private List<Long> bfSearchXRefStreamsOffsets = null;

    private boolean bfSearchTriggered = false;

    private final COSParser parser;
    private final COSDocument document;

    /**
     * Constructor. Triggers a brute force search for all objects of the document.
     *
     * @param cosDocument the corresponding COS document
     * @param cosParser the COSParser to be used for reading the pdf
     */
    public BruteForceParser(COSDocument cosDocument, COSParser cosParser)
    {
        document = cosDocument;
        parser = cosParser;
    }

    /**
     * Indicates whether the brute force search for objects was triggered.
     * 
     * @return true if the search was triggered
     */
    public boolean bfSearchTriggered()
    {
        return bfSearchTriggered;
    }

    /**
     * Returns all found objects of a brute force search.
     * 
     * @return map containing all found objects of a brute force search
     * 
     * @throws IOException if something went wrong
     * 
     */
    protected Map<COSObjectKey, Long> getBFCOSObjectOffsets() throws IOException
    {
        if (!bfSearchTriggered)
        {
            bfSearchTriggered = true;
            bfSearchForObjects();
        }
        return bfSearchCOSObjectKeyOffsets;
    }

    /**
     * Brute force search for every object in the pdf.
     * 
     * @throws IOException if something went wrong
     */
    private void bfSearchForObjects() throws IOException
    {
        long lastEOFMarker = bfSearchForLastEOFMarker();
        long originOffset = parser.getPosition();
        long currentOffset = MINIMUM_SEARCH_OFFSET;
        long lastObjectId = Long.MIN_VALUE;
        int lastGenID = Integer.MIN_VALUE;
        long lastObjOffset = Long.MIN_VALUE;
        char[] endobjString = "ndo".toCharArray();
        char[] endobjRemainingString = "bj".toCharArray();
        boolean endOfObjFound = false;
        do
        {
            parser.seek(currentOffset);
            int nextChar = parser.read();
            currentOffset++;
            if (BaseParser.isWhitespace(nextChar) && parser.isString(OBJ_MARKER))
            {
                long tempOffset = currentOffset - 2;
                parser.seek(tempOffset);
                int genID = parser.peek();
                // is the next char a digit?
                if (BaseParser.isDigit(genID))
                {
                    genID -= 48;
                    tempOffset--;
                    parser.seek(tempOffset);
                    if (parser.isWhitespace())
                    {
                        while (tempOffset > MINIMUM_SEARCH_OFFSET && parser.isWhitespace())
                        {
                            parser.seek(--tempOffset);
                        }
                        boolean objectIDFound = false;
                        while (tempOffset > MINIMUM_SEARCH_OFFSET && parser.isDigit())
                        {
                            parser.seek(--tempOffset);
                            objectIDFound = true;
                        }
                        if (objectIDFound)
                        {
                            parser.read();
                            long objectId = parser.readObjectNumber();
                            if (lastObjOffset > 0)
                            {
                                // add the former object ID only if there was a subsequent object ID
                                bfSearchCOSObjectKeyOffsets.put(
                                        new COSObjectKey(lastObjectId, lastGenID), lastObjOffset);
                            }
                            lastObjectId = objectId;
                            lastGenID = genID;
                            lastObjOffset = tempOffset + 1;
                            currentOffset += OBJ_MARKER.length - 1;
                            endOfObjFound = false;
                        }
                    }
                }
            }
            // check for "endo" as abbreviation for "endobj", as the pdf may be cut off
            // in the middle of the keyword, see PDFBOX-3936.
            // We could possibly implement a more intelligent algorithm if necessary
            else if (nextChar == 'e' && parser.isString(endobjString))
            {
                currentOffset += endobjString.length;
                parser.seek(currentOffset);
                if (parser.isEOF())
                {
                    endOfObjFound = true;
                }
                else if (parser.isString(endobjRemainingString))
                {
                    currentOffset += endobjRemainingString.length;
                    endOfObjFound = true;
                }
            }
        } while (currentOffset < lastEOFMarker && !parser.isEOF());
        if ((lastEOFMarker < Long.MAX_VALUE || endOfObjFound) && lastObjOffset > 0)
        {
            // if the pdf wasn't cut off in the middle or if the last object ends with a "endobj" marker
            // the last object id has to be added here so that it can't get lost as there isn't any subsequent object id
            bfSearchCOSObjectKeyOffsets.put(new COSObjectKey(lastObjectId, lastGenID),
                    lastObjOffset);
        }
        // reestablish origin position
        parser.seek(originOffset);
    }

    /**
     * Search for the offset of the given xref table/stream among those found by a brute force search.
     * 
     * @param xrefOffset the given offset to be searched for
     * 
     * @return the offset of the xref entry
     * @throws IOException if something went wrong
     */
    protected long bfSearchForXRef(long xrefOffset) throws IOException
    {
        long newOffset = -1;

        // initialize bfSearchXRefTablesOffsets -> not null
        if (bfSearchXRefTablesOffsets == null)
        {
            bfSearchXRefTablesOffsets = bfSearchForXRefTables();
        }
        // initialize bfSearchXRefStreamsOffsets -> not null
        if (bfSearchXRefStreamsOffsets == null)
        {
            bfSearchXRefStreamsOffsets = bfSearchForXRefStreams();
        }

        // TODO to be optimized, this won't work in every case
        long newOffsetTable = searchNearestValue(bfSearchXRefTablesOffsets, xrefOffset);

        // TODO to be optimized, this won't work in every case
        long newOffsetStream = searchNearestValue(bfSearchXRefStreamsOffsets, xrefOffset);

        // choose the nearest value
        if (newOffsetTable > -1 && newOffsetStream > -1)
        {
            long differenceTable = xrefOffset - newOffsetTable;
            long differenceStream = xrefOffset - newOffsetStream;
            if (Math.abs(differenceTable) > Math.abs(differenceStream))
            {
                newOffset = newOffsetStream;
                bfSearchXRefStreamsOffsets.remove(newOffsetStream);
            }
            else
            {
                newOffset = newOffsetTable;
                bfSearchXRefTablesOffsets.remove(newOffsetTable);
            }
        }
        else if (newOffsetTable > -1)
        {
            newOffset = newOffsetTable;
            bfSearchXRefTablesOffsets.remove(newOffsetTable);
        }
        else if (newOffsetStream > -1)
        {
            newOffset = newOffsetStream;
            bfSearchXRefStreamsOffsets.remove(newOffsetStream);
        }
        return newOffset;
    }

    private long searchNearestValue(List<Long> values, long offset)
    {
        long newValue = -1;
        Long currentDifference = null;
        int currentOffsetIndex = -1;
        int numberOfOffsets = values.size();
        // find the nearest value
        for (int i = 0; i < numberOfOffsets; i++)
        {
            long newDifference = offset - values.get(i);
            // find the nearest offset
            if (currentDifference == null
                    || (Math.abs(currentDifference) > Math.abs(newDifference)))
            {
                currentDifference = newDifference;
                currentOffsetIndex = i;
            }
        }
        if (currentOffsetIndex > -1)
        {
            newValue = values.get(currentOffsetIndex);
        }
        return newValue;
    }

    /**
     * Brute force search for all objects streams of a pdf.
     * 
     * @param xrefTable the cross reference table of the document
     * 
     * @throws IOException if something went wrong
     */
    protected void bfSearchForObjStreams(Map<COSObjectKey, Long> xrefTable) throws IOException
    {
        // save origin offset
        long originOffset = parser.getPosition();

        Map<Long, COSObjectKey> bfSearchForObjStreamOffsets = bfSearchForObjStreamOffsets();
        Map<COSObjectKey, Long> bfCOSObjectOffsets = getBFCOSObjectOffsets();
        Set<Entry<Long, COSObjectKey>> entries = bfSearchForObjStreamOffsets.entrySet();
        // log warning about skipped stream
        entries.stream() //
                .filter(o -> bfCOSObjectOffsets.get(o.getValue()) == null) //
                .forEach(o -> LOG.warn("Skipped incomplete object stream:{} at {}", o.getValue(),
                        o.getKey()));

        // collect all stream offsets
        List<Long> objStreamOffsets = entries.stream() //
                .filter(o -> bfCOSObjectOffsets.get(o.getValue()) != null) //
                .filter(o -> o.getKey().equals(bfCOSObjectOffsets.get(o.getValue()))) //
                .map(Map.Entry::getKey) //
                .collect(Collectors.toList());
        // add all found compressed objects to the brute force search result
        SecurityHandler<? extends ProtectionPolicy> securityHandler = parser.getSecurityHandler();
        for (Long offset : objStreamOffsets)
        {
            parser.seek(offset);
            long stmObjNumber = parser.readObjectNumber();
            int stmGenNumber = parser.readGenerationNumber();
            parser.readExpectedString(OBJ_MARKER, true);
            COSStream stream = null;
            try
            {
                COSDictionary dict = parser.parseCOSDictionary(false);
                stream = parser.parseCOSStream(dict);
                if (securityHandler != null)
                {
                    securityHandler.decryptStream(stream, stmObjNumber, stmGenNumber);
                }
                PDFObjectStreamParser objStreamParser = new PDFObjectStreamParser(stream, document);
                Map<Long, Integer> objectNumbers = objStreamParser.readObjectNumbers();
                for (Long objNumber : objectNumbers.keySet())
                {
                    COSObjectKey objKey = new COSObjectKey(objNumber, 0);
                    Long existingOffset = bfCOSObjectOffsets.get(objKey);
                    if (existingOffset != null && existingOffset < 0)
                    {
                        // translate stream object key to its offset
                        COSObjectKey objStmKey = new COSObjectKey(Math.abs(existingOffset), 0);
                        existingOffset = bfCOSObjectOffsets.get(objStmKey);
                    }
                    if (existingOffset == null || offset > existingOffset)
                    {
                        bfCOSObjectOffsets.put(objKey, -stmObjNumber);
                        xrefTable.put(objKey, -stmObjNumber);
                    }
                }
            }
            catch (IOException exception)
            {
                LOG.debug("Skipped corrupt stream: ({} 0 at offset {}", stmObjNumber, offset,
                        exception);
            }
            finally
            {
                if (stream != null)
                {
                    stream.close();
                }
            }
        }
        // restore origin offset
        parser.seek(originOffset);
    }

    /**
     * Brute force search for all trailer marker.
     * 
     * @param trailer dictionary to be used as trailer dictionary
     * 
     * @throws IOException if something went wrong
     */
    private boolean bfSearchForTrailer(COSDictionary trailer) throws IOException
    {
        long originOffset = parser.getPosition();
        parser.seek(MINIMUM_SEARCH_OFFSET);
        // search for trailer marker
        long trailerOffset = findString(TRAILER_MARKER);
        // the last trailer with a root but without an info entry, which is optional; with
        // incremental updates, the last trailer in the file belongs to the newest revision
        COSDictionary trailerWithoutInfo = null;
        while (trailerOffset != -1)
        {
            try
            {
                boolean rootFound = false;
                boolean infoFound = false;
                parser.skipSpaces();
                COSDictionary trailerDict = parser.parseCOSDictionary(true);
                COSObject rootObj = trailerDict.getCOSObject(COSName.ROOT);
                if (rootObj != null)
                {
                    // check if the dictionary can be dereferenced and is the one we are looking for
                    COSBase rootDict = rootObj.getObject();
                    if (rootDict instanceof COSDictionary && isCatalog((COSDictionary) rootDict))
                    {
                        rootFound = true;
                    }
                }
                COSObject infoObj = trailerDict.getCOSObject(COSName.INFO);
                if (infoObj != null)
                {
                    // check if the dictionary can be dereferenced and is the one we are looking for
                    COSBase infoDict = infoObj.getObject();
                    if (infoDict instanceof COSDictionary && isInfo((COSDictionary) infoDict))
                    {
                        infoFound = true;
                    }
                }
                if (rootFound && infoFound)
                {
                    trailer.setItem(COSName.INFO, infoObj);
                    copyTrailerItems(trailerDict, trailer);
                    return true;
                }
                // a trailer with an invalid info entry isn't used, the info dictionary may be
                // found when searching all objects
                if (rootFound && infoObj == null)
                {
                    trailerWithoutInfo = trailerDict;
                }
            }
            catch (IOException exception)
            {
                LOG.debug("An exception occurred during brute force search for trailer - ignoring",
                        exception);
            }
            trailerOffset = findString(TRAILER_MARKER);
        }
        parser.seek(originOffset);
        if (trailerWithoutInfo != null)
        {
            copyTrailerItems(trailerWithoutInfo, trailer);
            return true;
        }
        return false;
    }

    /**
     * Copies the encryption dictionary and the ID of the newest cross-reference stream which has an
     * encryption dictionary. The dictionary of a cross-reference stream is the trailer of a
     * document using cross-reference streams, the streams themselves aren't encrypted.
     *
     * @param trailer dictionary to be used as trailer dictionary
     * @return the dictionary of that cross-reference stream, or null if there is none
     * @throws IOException if something went wrong
     */
    private COSDictionary bfSearchForXRefStreamEncryption(COSDictionary trailer)
            throws IOException
    {
        long originOffset = parser.getPosition();
        Set<Long> xrefStreamOffsets = new HashSet<>(bfSearchForXRefStreams());
        parser.seek(originOffset);
        COSStream newestXRefStream = null;
        long newestOffset = -1;
        for (Entry<COSObjectKey, Long> entry : getBFCOSObjectOffsets().entrySet())
        {
            Long offset = entry.getValue();
            if (offset == null || offset <= newestOffset || !xrefStreamOffsets.contains(offset))
            {
                continue;
            }
            // only the cross-reference streams are parsed, other objects may be encrypted
            COSBase baseObject = document.getObjectFromPool(entry.getKey()).getObject();
            if (baseObject instanceof COSStream
                    && COSName.XREF.equals(((COSStream) baseObject).getCOSName(COSName.TYPE)))
            {
                COSStream xrefStream = (COSStream) baseObject;
                COSObject encObj = xrefStream.getCOSObject(COSName.ENCRYPT);
                if (encObj != null && encObj.getObject() instanceof COSDictionary)
                {
                    newestXRefStream = xrefStream;
                    newestOffset = offset;
                }
            }
        }
        if (newestXRefStream == null)
        {
            return null;
        }
        trailer.setItem(COSName.ENCRYPT, newestXRefStream.getCOSObject(COSName.ENCRYPT));
        COSBase idObj = newestXRefStream.getItem(COSName.ID);
        if (idObj instanceof COSArray)
        {
            trailer.setItem(COSName.ID, idObj);
        }
        return newestXRefStream;
    }

    /**
     * Decrypts the root and the info dictionary, they were parsed when searching for the trailer
     * before the decryption was prepared. Strings which are decrypted already are skipped.
     *
     * @param trailer the rebuilt trailer
     * @throws IOException if something went wrong
     */
    private void decryptTrailerObjects(COSDictionary trailer) throws IOException
    {
        SecurityHandler<ProtectionPolicy> securityHandler = parser.getSecurityHandler();
        if (securityHandler == null)
        {
            return;
        }
        for (COSName name : new COSName[] { COSName.ROOT, COSName.INFO })
        {
            COSObject object = trailer.getCOSObject(name);
            if (object != null && object.isDereferenced() && object.getKey() != null)
            {
                COSObjectKey key = object.getKey();
                securityHandler.decrypt(object.getObject(), key.getNumber(), key.getGeneration());
            }
        }
    }

    /**
     * Copies the root, the encryption dictionary and the ID of a found trailer.
     *
     * @param trailerDict the found trailer, its root has already been checked
     * @param trailer dictionary to be used as trailer dictionary
     */
    private void copyTrailerItems(COSDictionary trailerDict, COSDictionary trailer)
    {
        trailer.setItem(COSName.ROOT, trailerDict.getCOSObject(COSName.ROOT));
        COSObject encObj = trailerDict.getCOSObject(COSName.ENCRYPT);
        // check if the dictionary can be dereferenced
        // TODO check if the dictionary is an encryption dictionary?
        if (encObj != null && encObj.getObject() instanceof COSDictionary)
        {
            trailer.setItem(COSName.ENCRYPT, encObj);
        }
        COSBase idObj = trailerDict.getItem(COSName.ID);
        if (idObj instanceof COSArray)
        {
            trailer.setItem(COSName.ID, idObj);
        }
    }

    /**
     * Search for the different parts of the trailer dictionary.
     *
     * @param trailer dictionary to be used as trailer dictionary
     * @return true if the root was found, false if not.
     * 
     * @throws IOException if something went wrong
     */
    private boolean searchForTrailerItems(COSDictionary trailer) throws IOException
    {
        COSObject rootObject = null;
        COSObject infoObject = null;
        for (Entry<COSObjectKey, Long> entrySet : getBFCOSObjectOffsets().entrySet())
        {
            COSObjectKey currentKey = entrySet.getKey();
            COSObject cosObject = document.getObjectFromPool(currentKey);
            COSBase baseObject = cosObject.getObject();

            if (!(baseObject instanceof COSDictionary))
            {
                continue;
            }
            COSDictionary dictionary = (COSDictionary) baseObject;
            // document catalog
            if (isCatalog(dictionary))
            {
                rootObject = compareCOSObjects(cosObject, entrySet.getValue(), rootObject);
            }
            // info dictionary
            else if (isInfo(dictionary))
            {
                infoObject = compareCOSObjects(cosObject, entrySet.getValue(), infoObject);
            }
            // encryption dictionary, if existing, is lost
            // We can't run "Algorithm 2" from PDF specification because of missing ID
        }
        if (rootObject != null)
        {
            trailer.setItem(COSName.ROOT, rootObject);
        }
        if (infoObject != null)
        {
            trailer.setItem(COSName.INFO, infoObject);
        }
        return rootObject != null;
    }

    private COSObject compareCOSObjects(COSObject newObject, Long newOffset,
            COSObject currentObject)
    {
        if (currentObject != null && currentObject.getKey() != null)
        {
            COSObjectKey currentKey = currentObject.getKey();
            COSObjectKey newKey = newObject.getKey();
            // check if the current object is an updated version of the previous found object
            if (currentKey.getNumber() == newKey.getNumber())
            {
                return currentKey.getGeneration() < newKey.getGeneration() ? newObject
                        : currentObject;
            }
            // most likely the object with the bigger offset is the newer one
            Long currentOffset = document.getXrefTable().get(currentKey);
            return currentOffset != null && newOffset > currentOffset ? newObject : currentObject;
        }
        return newObject;
    }

    /**
     * Brute force search for the last EOF marker.
     * 
     * @throws IOException if something went wrong
     */
    private long bfSearchForLastEOFMarker() throws IOException
    {
        long lastEOFMarker = -1;
        long originOffset = parser.getPosition();
        parser.seek(MINIMUM_SEARCH_OFFSET);
        long tempMarker = findString(EOF_MARKER);
        while (tempMarker != -1)
        {
            try
            {
                // check if the following data is some valid pdf content
                // which most likely indicates that the pdf is linearized,
                // updated or just cut off somewhere in the middle
                parser.skipSpaces();
                if (!parser.isString(XREF_TABLE))
                {
                    parser.readObjectNumber();
                    parser.readGenerationNumber();
                }
            }
            catch (IOException exception)
            {
                // save the EOF marker as the following data is most likely some garbage
                LOG.debug("An exception occurred during brute force for last EOF - ignoring",
                        exception);
                lastEOFMarker = tempMarker;
            }
            tempMarker = findString(EOF_MARKER);
        }
        parser.seek(originOffset);
        // no EOF marker found
        if (lastEOFMarker == -1)
        {
            lastEOFMarker = Long.MAX_VALUE;
        }
        return lastEOFMarker;
    }

    /**
     * Search for all offsets of object streams within the given pdf
     * 
     * @return a map of all offsets for object streams
     * @throws IOException if something went wrong
     */
    private Map<Long, COSObjectKey> bfSearchForObjStreamOffsets() throws IOException
    {
        HashMap<Long, COSObjectKey> bfSearchObjStreamsOffsets = new HashMap<>();
        parser.seek(MINIMUM_SEARCH_OFFSET);
        char[] string = " obj".toCharArray();
        // search for object stream marker
        long positionObjStream = findString(OBJ_STREAM);
        while (positionObjStream != -1)
        {
            // search backwards for the beginning of the object
            long newOffset = -1;
            boolean objFound = false;
            for (int i = 1; i < 40 && !objFound; i++)
            {
                long currentOffset = positionObjStream - (i * 10);
                if (currentOffset > 0)
                {
                    parser.seek(currentOffset);
                    for (int j = 0; j < 10; j++)
                    {
                        if (parser.isString(string))
                        {
                            long tempOffset = currentOffset - 1;
                            parser.seek(tempOffset);
                            // is the next char a digit?
                            if (parser.isDigit())
                            {
                                tempOffset--;
                                parser.seek(tempOffset);
                                if (parser.isSpace())
                                {
                                    int length = 0;
                                    parser.seek(--tempOffset);
                                    while (tempOffset > MINIMUM_SEARCH_OFFSET && parser.isDigit())
                                    {
                                        parser.seek(--tempOffset);
                                        length++;
                                    }
                                    if (length > 0)
                                    {
                                        parser.read();
                                        newOffset = parser.getPosition();
                                        long objNumber = parser.readObjectNumber();
                                        int genNumber = parser.readGenerationNumber();
                                        COSObjectKey streamObjectKey = new COSObjectKey(objNumber,
                                                genNumber);
                                        bfSearchObjStreamsOffsets.put(newOffset, streamObjectKey);
                                    }
                                }
                            }
                            LOG.debug("Dictionary start for object stream -> {}", newOffset);
                            objFound = true;
                            break;
                        }
                        else
                        {
                            currentOffset++;
                            parser.read();
                        }
                    }
                }
            }
            parser.seek(positionObjStream + OBJ_STREAM.length);
            positionObjStream = findString(OBJ_STREAM);
        }
        return bfSearchObjStreamsOffsets;
    }

    /**
     * Brute force search for all xref entries (tables).
     * 
     * @throws IOException if something went wrong
     */
    private List<Long> bfSearchForXRefTables() throws IOException
    {
        List<Long> bfSearchXRefTablesOffsets = new ArrayList<>();
        // a pdf may contain more than one xref entry
        parser.seek(MINIMUM_SEARCH_OFFSET);
        // search for xref tables
        long newOffset = findString(XREF_TABLE);
        while (newOffset != -1)
        {
            parser.seek(newOffset - 1);
            // ensure that we don't read "startxref" instead of "xref"
            if (parser.isWhitespace())
            {
                bfSearchXRefTablesOffsets.add(newOffset);
            }
            parser.seek(newOffset + 4);
            newOffset = findString(XREF_TABLE);
        }
        return bfSearchXRefTablesOffsets;
    }

    /**
     * Brute force search for all /XRef entries (streams).
     * 
     * @throws IOException if something went wrong
     */
    private List<Long> bfSearchForXRefStreams() throws IOException
    {
        List<Long> bfSearchXRefStreamsOffsets = new ArrayList<>();
        // a pdf may contain more than one /XRef entry
        parser.seek(MINIMUM_SEARCH_OFFSET);
        // search for XRef streams
        String objString = " obj";
        char[] string = objString.toCharArray();
        long xrefOffset = findString(XREF_STREAM);
        while (xrefOffset != -1)
        {
            // search backwards for the beginning of the stream
            long newOffset = -1;
            boolean objFound = false;
            for (int i = 1; i < 40 && !objFound; i++)
            {
                long currentOffset = xrefOffset - (i * 10);
                if (currentOffset > 0)
                {
                    parser.seek(currentOffset);
                    for (int j = 0; j < 10; j++)
                    {
                        if (parser.isString(string))
                        {
                            long tempOffset = currentOffset - 1;
                            parser.seek(tempOffset);
                            // is the next char a digit?
                            if (parser.isDigit())
                            {
                                tempOffset--;
                                parser.seek(tempOffset);
                                if (parser.isSpace())
                                {
                                    int length = 0;
                                    parser.seek(--tempOffset);
                                    while (tempOffset > MINIMUM_SEARCH_OFFSET && parser.isDigit())
                                    {
                                        parser.seek(--tempOffset);
                                        length++;
                                    }
                                    if (length > 0)
                                    {
                                        parser.read();
                                        newOffset = parser.getPosition();
                                    }
                                }
                            }
                            LOG.debug("Fixed reference for xref stream {} -> {}", xrefOffset,
                                    newOffset);
                            objFound = true;
                            break;
                        }
                        else
                        {
                            currentOffset++;
                            parser.read();
                        }
                    }
                }
            }
            if (newOffset > -1)
            {
                bfSearchXRefStreamsOffsets.add(newOffset);
            }
            parser.seek(xrefOffset + 5);
            xrefOffset = findString(XREF_STREAM);
        }
        return bfSearchXRefStreamsOffsets;
    }

    /**
     * Tell if the dictionary is an info dictionary.
     * 
     * @param dictionary the dictionary to be checked
     * @return true if the given dictionary is an info dictionary
     */
    private boolean isInfo(COSDictionary dictionary)
    {
        if (dictionary.containsKey(COSName.PARENT) || dictionary.containsKey(COSName.A)
                || dictionary.containsKey(COSName.DEST))
        {
            return false;
        }
        return dictionary.containsKey(COSName.MOD_DATE) || dictionary.containsKey(COSName.TITLE)
                || dictionary.containsKey(COSName.AUTHOR)
                || dictionary.containsKey(COSName.SUBJECT)
                || dictionary.containsKey(COSName.KEYWORDS)
                || dictionary.containsKey(COSName.CREATOR)
                || dictionary.containsKey(COSName.PRODUCER)
                || dictionary.containsKey(COSName.CREATION_DATE);
    }

    /**
     * Tell if the dictionary is a PDF or FDF catalog.
     * 
     * @param dictionary the dictionary to be tested
     * @return true if the given dictionary is a root dictionary
     */
    private boolean isCatalog(COSDictionary dictionary)
    {
        return COSName.CATALOG.equals(dictionary.getCOSName(COSName.TYPE))
                || dictionary.containsKey(COSName.FDF);
    }

    /**
     * Search for the given string. The search starts at the current position and returns the start position if the
     * string was found. -1 is returned if there isn't any further occurrence of the given string. After returning the
     * current position is either the end of the string or the end of the input.
     * 
     * @param string the string to be searched
     * @return the start position of the found string
     * @throws IOException if something went wrong
     */
    private long findString(char[] string) throws IOException
    {
        long position = -1L;
        int stringLength = string.length;
        int counter = 0;
        int readChar = parser.read();
        while (readChar != -1)
        {
            if (readChar == string[counter])
            {
                if (counter == 0)
                {
                    position = parser.getPosition() - 1;
                }
                counter++;
                if (counter == stringLength)
                {
                    return position;
                }
            }
            else if (counter > 0)
            {
                counter = 0;
                position = -1L;
                continue;
            }
            readChar = parser.read();
        }
        return position;
    }

    /**
     * Rebuild the trailer dictionary if startxref can't be found.
     *
     * @param xrefTable the cross reference table of the pdf
     * 
     * @return the rebuild trailer dictionary
     * 
     * @throws IOException if something went wrong
     */
    protected COSDictionary rebuildTrailer(Map<COSObjectKey, Long> xrefTable) throws IOException
    {
        // use a new trailer resolver
        XrefTrailerResolver trailerResolver = new XrefTrailerResolver();
        // use the found objects to rebuild the trailer resolver
        trailerResolver.nextXrefObj(0, XRefType.TABLE);
        getBFCOSObjectOffsets().forEach(trailerResolver::setXRef);
        trailerResolver.setStartxref(0);
        // transfer xref-table to document
        document.getXrefTable().clear();
        document.addXRefTable(trailerResolver.getXrefTable());
        // remember the highest XRef object number to avoid it being reused in incremental saving
        Long maxValue = document.getXrefTable().keySet().stream() //
                .map(COSObjectKey::getNumber) //
                .reduce(Long::max) //
                .orElse(0L);
        document.setHighestXRefObjectNumber(maxValue);

        COSDictionary trailer = trailerResolver.getTrailer();
        document.setTrailer(trailer);
        xrefTable.putAll(trailerResolver.getXrefTable());
        boolean searchForObjStreamsDone = false;
        COSDictionary xrefStreamTrailer = null;
        if (!bfSearchForTrailer(trailer))
        {
            // a document with cross-reference streams has no trailer, its objects and object
            // streams can only be read after the decryption was prepared
            xrefStreamTrailer = bfSearchForXRefStreamEncryption(trailer);
            if (xrefStreamTrailer != null)
            {
                parser.prepareDecryption();
            }
            if (!searchForTrailerItems(trailer))
            {
                // root entry wasn't found, maybe it is part of an object stream
                // brute force search for all object streams.
                bfSearchForObjStreams(xrefTable);
                searchForObjStreamsDone = true;
                // search again for the root entry
                searchForTrailerItems(trailer);
            }
        }
        // prepare decryption if necessary
        parser.prepareDecryption();
        decryptTrailerObjects(trailer);
        if (!searchForObjStreamsDone)
        {
            // brute force search for all object streams.
            bfSearchForObjStreams(xrefTable);
        }
        if (xrefStreamTrailer != null && trailer.getItem(COSName.INFO) == null)
        {
            // the info dictionary may be part of an object stream, which are searched now
            COSObject infoObj = xrefStreamTrailer.getCOSObject(COSName.INFO);
            if (infoObj != null && infoObj.getObject() instanceof COSDictionary
                    && isInfo((COSDictionary) infoObj.getObject()))
            {
                trailer.setItem(COSName.INFO, infoObj);
            }
        }
        return trailer;
    }

}
