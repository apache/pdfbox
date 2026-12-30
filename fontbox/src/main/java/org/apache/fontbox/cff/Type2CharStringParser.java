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
package org.apache.fontbox.cff;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * This class represents a converter for a mapping into a Type2-sequence.
 * @author Villu Ruusmann
 */
public class Type2CharStringParser
{
    private int hstemCount = 0;
    private int vstemCount = 0;
    private List<Object> sequence = null;
    private int subrNesting = 0;
    private long subrByteCount = 0;
    @SuppressWarnings("unused")
    private final String fontName;
    @SuppressWarnings("unused")
    private final String glyphName;

    // The format allows 10 nested subroutine calls, but fonts in use exceed that. This is only a
    // safeguard against endless recursion.
    protected static final int MAX_SUBR_NESTING = 50;

    // Limit for the total number of subroutine bytes parsed for a single glyph. Subroutines that
    // call each other repeatedly can otherwise cause exponential work within the nesting limit.
    protected static final long MAX_SUBR_BYTES = 1L << 20;

    /**
     * Constructs a new Type1CharStringParser object for a Type 1-equivalent font.
     *
     * @param fontName font name
     * @param glyphName glyph name
     */
    public Type2CharStringParser(String fontName, String glyphName)
    {
        this.fontName = fontName;
        this.glyphName = glyphName;
    }

    /**
     * Constructs a new Type1CharStringParser object for a CID-Keyed font.
     *
     * @param fontName font name
     * @param cid CID
     */
    public Type2CharStringParser(String fontName, int cid)
    {
        this.fontName = fontName;
        this.glyphName = String.format(Locale.US, "%04x", cid); // for debugging only
    }

    /**
     * The given byte array will be parsed and converted to a Type2 sequence.
     * @param bytes the given mapping as byte array
     * @param globalSubrIndex array containing all global subroutines
     * @param localSubrIndex array containing all local subroutines
     * 
     * @return the Type2 sequence
     * @throws IOException if an error occurs during reading
     */
    public List<Object> parse(byte[] bytes, byte[][] globalSubrIndex, byte[][] localSubrIndex) throws IOException
    {
        return parse(bytes, globalSubrIndex, localSubrIndex, true);
    }
    
    private List<Object> parse(byte[] bytes, byte[][] globalSubrIndex, byte[][] localSubrIndex, boolean init) throws IOException
    {
        if (init) 
        {
            hstemCount = 0;
            vstemCount = 0;
            subrNesting = 0;
            subrByteCount = 0;
            sequence = new ArrayList<Object>();
        }
        DataInput input = new DataInput(bytes);

        while (input.hasRemaining())
        {
            int b0 = input.readUnsignedByte();
            if (b0 == 10)
            {
                // process subr command
                processCallSubr(globalSubrIndex, localSubrIndex);
            }
            else if (b0 == 29)
            {
                // process globalsubr command
                processCallGSubr(globalSubrIndex, localSubrIndex);
            }
            else if (b0 >= 0 && b0 <= 27)
            {
                sequence.add(readCommand(b0, input));
            } 
            else if (b0 == 28)
            {
                sequence.add(readNumber(b0, input));
            } 
            else if (b0 >= 29 && b0 <= 31)
            {
                sequence.add(readCommand(b0, input));
            } 
            else if (b0 >= 32 && b0 <= 255)
            {
                sequence.add(readNumber(b0, input));
            }
            else
            {
                throw new IllegalArgumentException();
            }
        }
        return sequence;
    }

    private void processCallSubr(byte[][] globalSubrIndex, byte[][] localSubrIndex)
            throws IOException
    {
        if (localSubrIndex != null && localSubrIndex.length > 0)
        {
            byte[] subrBytes = getSubrBytes(localSubrIndex);
            processSubr(globalSubrIndex, localSubrIndex, subrBytes);
        }
    }

    private void processCallGSubr(byte[][] globalSubrIndex, byte[][] localSubrIndex)
            throws IOException
    {
        if (globalSubrIndex != null && globalSubrIndex.length > 0)
        {
            byte[] subrBytes = getSubrBytes(globalSubrIndex);
            processSubr(globalSubrIndex, localSubrIndex, subrBytes);
        }
    }

    private void processSubr(byte[][] globalSubrIndex, byte[][] localSubrIndex,
            byte[] subrBytes) throws IOException
    {
        if (subrNesting >= MAX_SUBR_NESTING)
        {
            throw new IOException("Subroutines are nested more than " + MAX_SUBR_NESTING
                    + " levels deep in font " + fontName);
        }
        subrByteCount += subrBytes.length;
        if (subrByteCount > MAX_SUBR_BYTES)
        {
            throw new IOException("Subroutines exceed the limit of " + MAX_SUBR_BYTES
                    + " bytes in font " + fontName);
        }
        subrNesting++;
        parse(subrBytes, globalSubrIndex, localSubrIndex, false);
        subrNesting--;
        // the subroutine may be empty, with nothing left after removing the operand
        if (sequence.isEmpty())
        {
            return;
        }
        Object lastItem = sequence.get(sequence.size() - 1);
        if (lastItem instanceof CharStringCommand
                && ((CharStringCommand) lastItem).getKey().getValue()[0] == 11)
        {
            sequence.remove(sequence.size() - 1); // remove "return" command
        }
    }

    private byte[] getSubrBytes(byte[][] subrIndex) throws IOException
    {
        if (sequence.isEmpty() || !(sequence.get(sequence.size() - 1) instanceof Integer))
        {
            throw new IOException("Subroutine call without an integer operand in font " + fontName);
        }
        int subrNumber = calculateSubrNumber((Integer) sequence.remove(sequence.size() - 1),
                subrIndex.length);
        if (subrNumber < 0 || subrNumber >= subrIndex.length)
        {
            throw new IOException("Subroutine index " + subrNumber + " is out of range [0, "
                    + subrIndex.length + ") in font " + fontName);
        }
        return subrIndex[subrNumber];
    }

    private int calculateSubrNumber(int operand, int subrIndexlength)
    {
        if (subrIndexlength < 1240)
        {
            return 107 + operand;
        }
        if (subrIndexlength < 33900)
        {
            return 1131 + operand;
        }
        return 32768 + operand;
    }

    private CharStringCommand readCommand(int b0, DataInput input) throws IOException
    {

        if (b0 == 1 || b0 == 18)
        {
            hstemCount += peekNumbers().size() / 2;
        } 
        else if (b0 == 3 || b0 == 19 || b0 == 20 || b0 == 23)
        {
            vstemCount += peekNumbers().size() / 2;
        } // End if

        if (b0 == 12)
        {
            int b1 = input.readUnsignedByte();

            return new CharStringCommand(b0, b1);
        } 
        else if (b0 == 19 || b0 == 20)
        {
            int[] value = new int[1 + getMaskLength()];
            value[0] = b0;

            for (int i = 1; i < value.length; i++)
            {
                value[i] = input.readUnsignedByte();
            }

            return new CharStringCommand(value);
        }

        return new CharStringCommand(b0);
    }

    private Number readNumber(int b0, DataInput input) throws IOException
    {

        if (b0 == 28)
        {
            return (int) input.readShort();
        } 
        else if (b0 >= 32 && b0 <= 246)
        {
            return b0 - 139;
        } 
        else if (b0 >= 247 && b0 <= 250)
        {
            int b1 = input.readUnsignedByte();

            return (b0 - 247) * 256 + b1 + 108;
        } 
        else if (b0 >= 251 && b0 <= 254)
        {
            int b1 = input.readUnsignedByte();

            return -(b0 - 251) * 256 - b1 - 108;
        }
        else if (b0 == 255)
        {
            short value = input.readShort();
            // 16.16 fixed point: the lower bytes are the fraction in units of 1/65536
            double fraction = input.readUnsignedShort() / 65536d;
            return value + fraction;
        } 
        else
        {
            throw new IllegalArgumentException();
        }
    }

    private int getMaskLength()
    {
        int hintCount = hstemCount + vstemCount;
        int length = hintCount / 8; 
        if (hintCount % 8 > 0)
        {
            length++;
        }
        return length;
    }

    private List<Number> peekNumbers()
    {
        List<Number> numbers = new ArrayList<Number>();
        for (int i = sequence.size() - 1; i > -1; i--)
        {
            Object object = sequence.get(i);

            if (!(object instanceof Number))
            {
                return numbers;
            }
            numbers.add(0, (Number) object);
        }
        return numbers;
    }
}
