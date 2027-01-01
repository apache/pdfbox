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
package org.apache.pdfbox.pdmodel.interactive.action;

import java.io.IOException;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationScreen;
import org.apache.pdfbox.pdmodel.interactive.media.PDRendition;

/**
 * 12.6.4.13 Rendition Actions
 *
 * @author Tilman Hausherr
 */
public class PDActionRendition extends PDAction
{

    /**
     * This type of action this object represents.
     */
    public static final String SUB_TYPE = "Rendition";

    /**
     * Default constructor.
     */
    public PDActionRendition()
    {
        setSubType(SUB_TYPE);
    }

    /**
     * Constructor.
     *
     * @param a The action dictionary.
     */
    public PDActionRendition(COSDictionary a)
    {
        super(a);
    }

    /**
     * Get the operation to perform when the action is triggered.
     *
     * @return A number between 0 and 4, or -1 if none is defined.
     */
    public int getOperation()
    {
        return action.getInt(COSName.OP);
    }

    /**
     * Set the operation to perform when the action is triggered.
     *
     * @param op A number between 0 and 4, or -1 to remove.
     */
    public void setOperation(int op)
    {
        if (op == -1)
        {
            action.removeItem(COSName.OP);
            return;
        }
        if (op < 0 || op > 4)
        {
            throw new IllegalArgumentException("Allowed parameter -1..4 only, passed value: " + op);
        }
        action.setInt(COSName.OP, op);
    }

    /**
     * @return The Javascript code or null if there isn't any.
     */
    public String getJavaScript()
    {
        COSBase base = action.getDictionaryObject(COSName.JS);
        if (base instanceof COSString)
        {
            return ((COSString) base).getString();
        }
        if (base instanceof COSStream)
        {
            return ((COSStream) base).toTextString();
        }
        return null;
    }

    /**
     * Set the JavaScript code or null or empty to remove it.
     *
     * @param js
     */
    public void setJavaScript(String js)
    {
        if (js == null || js.isEmpty())
        {
            action.removeItem(COSName.JS);
        }
        else
        {
            // if users want to pass larger code in the future, when we should set a stream
            action.setString(COSName.JS, js);
        }
    }

    /**
     * Get the screen annotation for this action (required if the operation is between 0 and 4)
     *
     * @return a screen annotation or null.
     * @throws IOException if the annotation isn't a screen annotation.
     */
    public PDAnnotationScreen getAnnotation() throws IOException
    {
        COSDictionary dict = action.getCOSDictionary(COSName.AN);
        if (dict == null)
        {
            return null;
        }
        PDAnnotation ann = PDAnnotation.createAnnotation(dict);
        if (ann instanceof PDAnnotationScreen)
        {
            return (PDAnnotationScreen) ann;
        }
        throw new IOException("Expected screen annotation, but got: " + ann);
    }

    /**
     * Set the screen annotation for this action (required if the operation is between 0 and 4)
     *
     * @param ann a screen annotation.
     */
    public void setAnnotation(PDAnnotationScreen ann)
    {
        action.setItem(COSName.AN, ann);
    }

    // see 13.2.3, “Renditions”).
    public PDRendition getRendition()
    {
        COSDictionary dict = action.getCOSDictionary(COSName.R);
        if (dict == null)
        {
            return null;
        }
        return new PDRendition(dict);
    }

    public void setRendition(PDRendition rendition)
    {
        action.setItem(COSName.R, rendition);
    }

    //TODO R (dictionary Rendition)

    // PDMediaRendition S MR SR C P SP MH BE C MinScreenSize CT PL TF BU / SelectorRendition R
}
