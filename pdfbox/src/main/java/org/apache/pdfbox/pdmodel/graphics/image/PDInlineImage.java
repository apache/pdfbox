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
package org.apache.pdfbox.pdmodel.graphics.image;

import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.filter.DecodeOptions;
import org.apache.pdfbox.filter.DecodeResult;
import org.apache.pdfbox.filter.Filter;
import org.apache.pdfbox.filter.FilterFactory;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.COSArrayList;
import org.apache.pdfbox.pdmodel.graphics.color.PDColorSpace;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceGray;

/**
 * An inline image object which uses a special syntax to express the data for a
 * small image directly within the content stream.
 *
 * @author Ben Litchfield
 * @author John Hewson
 */
public final class PDInlineImage implements PDImage
{
    private static final Log LOG = LogFactory.getLog(PDInlineImage.class);

    /**
     * Factor for the most data that a filter may produce when decoding an inline image, relative
     * to the larger of the length that the image dimensions need and the length of the encoded
     * data. Decoding stops when a filter produces more, so that a small inline image can't decode
     * into a huge amount of data.
     * <p>
     * The factor is an assumption. It covers filters that legitimately produce more data than the
     * image dimensions need:
     * <ul>
     * <li>ASCIIHexDecode after FlateDecode: the intermediate data is twice as long as the image
     * data.</li>
     * <li>DCTDecode, if the JPEG data has more components than the colour space, e.g. CMYK data
     * with DeviceGray: up to four times as long.</li>
     * </ul>
     * The length of the encoded data as lower bound covers small images, whose encoded data, e.g.
     * a JPEG with its headers, can be much longer than the image data.
     */
    private static final int MAX_DECODED_LENGTH_FACTOR = 4;

    /**
     * Factor for the initial size of the buffer for decoding an inline image, relative to the
     * length of the encoded data. The buffer starts at the length that the image dimensions need,
     * but at most at this multiple of the encoded data, so that dimensions that are far too large
     * don't allocate memory before any data is decoded.
     * <p>
     * The factor is an assumption: the PDF specification recommends that the data of an inline
     * image is at most 4 KB (ISO 32000-2, 8.9.7), so the buffer usually starts at the right size,
     * and at most at 64 KB.
     */
    private static final int INITIAL_BUFFER_FACTOR = 16;

    /**
     * Number of colour components for the expected length if the colour space can't be
     * determined. The assumption is CMYK, the device colour space with the most components.
     */
    private static final int DEFAULT_NUMBER_OF_COMPONENTS = 4;

    // image parameters
    private final COSDictionary parameters;

    // the current resources, contains named color spaces
    private final PDResources resources;

    // image data
    private final byte[] rawData;
    private final byte[] decodedData;

    /**
     * Creates an inline image from the given parameters and data.
     *
     * @param parameters the image parameters
     * @param data the image data
     * @param resources the current resources
     * @throws IOException if the stream cannot be decoded
     */
    public PDInlineImage(COSDictionary parameters, byte[] data, PDResources resources)
            throws IOException
    {
        this.parameters = parameters;
        this.resources = resources;
        this.rawData = data;

        List<String> filters = getFilters();
        if (filters == null || filters.isEmpty())
        {
            this.decodedData = data;
        }
        else
        {
            byte[] decoded = decode(filters, filters.size(), true);
            // an image whose data is too long is empty, and is skipped
            this.decodedData = decoded != null ? decoded : new byte[0];
        }
    }

    /**
     * Decodes the raw data with the first filters of this image. Decoding stops if a filter
     * produces more data than {@link #MAX_DECODED_LENGTH_FACTOR} allows.
     *
     * @param filters the filters of this image
     * @param count the number of filters to apply
     * @param repairParameters whether to add the parameters repaired by the last filter to the
     * image parameters
     * @return the decoded data, or null if a filter produced too much data
     * @throws IOException if the data cannot be decoded
     */
    private byte[] decode(List<String> filters, int count, boolean repairParameters)
            throws IOException
    {
        long expectedLength = getExpectedLength();
        long maxLength = Math.max(expectedLength, rawData.length);
        maxLength = maxLength > Long.MAX_VALUE / MAX_DECODED_LENGTH_FACTOR ? Long.MAX_VALUE
                : maxLength * MAX_DECODED_LENGTH_FACTOR;
        int initialLength = rawData.length;
        if (expectedLength > 0)
        {
            long length = Math.min(expectedLength, (long) rawData.length * INITIAL_BUFFER_FACTOR);
            initialLength = (int) Math.min(length, Integer.MAX_VALUE - 8);
        }

        ByteArrayInputStream in = new ByteArrayInputStream(rawData);
        ByteArrayOutputStream out = new ByteArrayOutputStream(initialLength);
        byte[] ba = rawData;
        DecodeResult decodeResult = null;
        for (int i = 0; i < count; i++)
        {
            // TODO handling of abbreviated names belongs here, rather than in other classes
            out.reset();
            Filter filter = FilterFactory.INSTANCE.getFilter(filters.get(i));
            LimitedOutputStream limitedOut = new LimitedOutputStream(out, maxLength);
            try
            {
                decodeResult = filter.decode(in, limitedOut, parameters, i);
            }
            catch (IOException e)
            {
                if (!limitedOut.isLimitExceeded())
                {
                    throw e;
                }
            }
            // also checked without exception, in case the filter caught it
            if (limitedOut.isLimitExceeded())
            {
                LOG.warn("Inline image skipped, its data decoded with " + filters.get(i)
                        + " is longer than " + maxLength + " bytes");
                return null;
            }
            ba = out.toByteArray();
            in = new ByteArrayInputStream(ba);
        }

        // repair parameters
        if (repairParameters && decodeResult != null)
        {
            parameters.addAll(decodeResult.getParameters());
        }
        return ba;
    }

    /**
     * Returns the length of the image data that the image dimensions need. 0 limits the decoded
     * data to {@link #MAX_DECODED_LENGTH_FACTOR} times the encoded data.
     *
     * @return the length, or 0 if the dimensions are missing or invalid
     */
    private long getExpectedLength()
    {
        int width = getWidth();
        int height = getHeight();
        int bitsPerComponent = getBitsPerComponent();
        if (width <= 0 || height <= 0 || bitsPerComponent <= 0)
        {
            return 0;
        }
        int numberOfComponents;
        try
        {
            numberOfComponents = getColorSpace().getNumberOfComponents();
        }
        catch (IOException e)
        {
            LOG.debug("Could not determine the inline image colour space, assuming "
                    + DEFAULT_NUMBER_OF_COMPONENTS + " components", e);
            numberOfComponents = DEFAULT_NUMBER_OF_COMPONENTS;
        }
        long rowLength = ((long) width * numberOfComponents * bitsPerComponent + 7) / 8;
        return rowLength > Long.MAX_VALUE / height ? Long.MAX_VALUE : rowLength * height;
    }

    @Override
    public COSBase getCOSObject()
    {
        return parameters;
    }

    @Override
    public int getBitsPerComponent()
    {
        if (isStencil())
        {
            return 1;
        }
        else
        {
            return parameters.getInt(COSName.BPC, COSName.BITS_PER_COMPONENT, -1);
        }
    }

    @Override
    public void setBitsPerComponent(int bitsPerComponent)
    {
        parameters.setInt(COSName.BPC, bitsPerComponent);
    }

    @Override
    public PDColorSpace getColorSpace() throws IOException
    {
        COSBase cs = parameters.getDictionaryObject(COSName.CS, COSName.COLORSPACE);
        if (cs != null)
        {
            return createColorSpace(cs);
        }
        else if (isStencil())
        {
            // stencil mask color space must be gray, it is often missing
            return PDDeviceGray.INSTANCE;
        }
        else
        {
            // an image without a color space is always broken
            throw new IOException("could not determine inline image color space");
        }
    }
    
    // deliver the long name of a device colorspace, or the parameter
    private COSBase toLongName(COSBase cs)
    {
        if (COSName.RGB.equals(cs))
        {
            return COSName.DEVICERGB;
        }
        if (COSName.CMYK.equals(cs))
        {
            return COSName.DEVICECMYK;
        }
        if (COSName.G.equals(cs))
        {
            return COSName.DEVICEGRAY;
        }
        return cs;
    }
    
    private PDColorSpace createColorSpace(COSBase cs) throws IOException
    {
        if (cs instanceof COSName)
        {
            return PDColorSpace.create(toLongName(cs), resources);
        }

        if (cs instanceof COSArray && ((COSArray) cs).size() > 1)
        {
            COSArray srcArray = (COSArray) cs;
            COSBase csType = srcArray.get(0);
            if (COSName.I.equals(csType) || COSName.INDEXED.equals(csType))
            {
                COSArray dstArray = new COSArray();
                dstArray.addAll(srcArray);
                dstArray.set(0, COSName.INDEXED);
                dstArray.set(1, toLongName(srcArray.get(1)));
                return PDColorSpace.create(dstArray, resources);
            }

            throw new IOException("Illegal type of inline image color space: " + csType);
        }

        throw new IOException("Illegal type of object for inline image color space: " + cs);
    }

    @Override
    public void setColorSpace(PDColorSpace colorSpace)
    {
        COSBase base = null;
        if (colorSpace != null)
        {
            base = colorSpace.getCOSObject();
        }
        parameters.setItem(COSName.CS, base);
    }

    @Override
    public int getHeight()
    {
        return parameters.getInt(COSName.H, COSName.HEIGHT, -1);
    }

    @Override
    public void setHeight(int height)
    {
        parameters.setInt(COSName.H, height);
    }

    @Override
    public int getWidth()
    {
        return parameters.getInt(COSName.W, COSName.WIDTH, -1);
    }

    @Override
    public void setWidth(int width)
    {
        parameters.setInt(COSName.W, width);
    }

    @Override
    public boolean getInterpolate()
    {
        return parameters.getBoolean(COSName.I, COSName.INTERPOLATE, false);
    }

    @Override
    public void setInterpolate(boolean value)
    {
        parameters.setBoolean(COSName.I, value);
    }

    /**
     * Returns a list of filters applied to this stream, or null if there are none.
     *
     * @return a list of filters applied to this stream
     */
    // TODO return an empty list if there are none?
    public List<String> getFilters()
    {
        List<String> names = null;
        COSBase filters = parameters.getDictionaryObject(COSName.F, COSName.FILTER);
        if (filters instanceof COSName)
        {
            COSName name = (COSName) filters;
            names = new COSArrayList<String>(name.getName(), name, parameters, COSName.FILTER);
        }
        else if (filters instanceof COSArray)
        {
            names = COSArrayList.convertCOSNameCOSArrayToList((COSArray) filters);
        }
        return names;
    }

    /**
     * Sets which filters are applied to this stream.
     *
     * @param filters the filters to apply to this stream.
     */
    public void setFilters(List<String> filters)
    {
        COSBase obj = COSArrayList.convertStringListToCOSNameCOSArray(filters);
        parameters.setItem(COSName.F, obj);
    }

    @Override
    public void setDecode(COSArray decode)
    {
        parameters.setItem(COSName.D, decode);
    }

    @Override
    public COSArray getDecode()
    {
        COSBase decode = parameters.getDictionaryObject(COSName.D, COSName.DECODE);
        if (decode instanceof COSArray)
        {
            return (COSArray) decode;
        }
        return null;
    }

    @Override
    public boolean isStencil()
    {
        return parameters.getBoolean(COSName.IM, COSName.IMAGE_MASK, false);
    }

    @Override
    public void setStencil(boolean isStencil)
    {
        parameters.setBoolean(COSName.IM, isStencil);
    }

    @Override
    public InputStream createInputStream() throws IOException
    {
        return new ByteArrayInputStream(decodedData);
    }

    @Override
    public InputStream createInputStream(DecodeOptions options) throws IOException
    {
        // Decode options are irrelevant for inline image, as the data is always buffered.
        return createInputStream();
    }

    @Override
    public InputStream createInputStream(List<String> stopFilters) throws IOException
    {
        List<String> filters = getFilters();
        int count = 0;
        while (filters != null && count < filters.size()
                && !stopFilters.contains(filters.get(count)))
        {
            count++;
        }
        if (count == 0)
        {
            return new ByteArrayInputStream(rawData);
        }
        byte[] decoded = decode(filters, count, false);
        return new ByteArrayInputStream(decoded != null ? decoded : new byte[0]);
    }

    @Override
    public boolean isEmpty()
    {
        return decodedData.length == 0;
    }

    /**
     * Returns the inline image data.
     */
    public byte[] getData()
    {
        return decodedData;
    }
    
    @Override
    public BufferedImage getImage() throws IOException
    {
        return SampledImageReader.getRGBImage(this, null);
    }

    @Override
    public BufferedImage getImage(Rectangle region, int subsampling) throws IOException
    {
        return SampledImageReader.getRGBImage(this, region, subsampling, null);
    }

    @Override
    public WritableRaster getRawRaster() throws IOException
    {
        return SampledImageReader.getRawRaster(this);
    }

    @Override
    public BufferedImage getRawImage() throws IOException
    {
        return getColorSpace().toRawImage(getRawRaster());
    }

    @Override
    public BufferedImage getStencilImage(Paint paint) throws IOException
    {
        if (!isStencil())
        {
            throw new IllegalStateException("Image is not a stencil");
        }
        return SampledImageReader.getStencilImage(this, paint);
    }

    /**
     * Returns the color key mask array associated with this image, or null if
     * there is none.
     *
     * @return Mask Image XObject
     * @deprecated inline images don't have a color key mask.
     */
    @Deprecated
    public COSArray getColorKeyMask()
    {
        COSBase mask = parameters.getDictionaryObject(COSName.IM, COSName.MASK);
        if (mask instanceof COSArray)
        {
            return (COSArray) mask;
        }
        return null;
    }

    /**
     * Returns the suffix for this image type, e.g. jpg/png.
     *
     * @return The image suffix.
     */
    @Override
    public String getSuffix()
    {
        List<String> filters = getFilters();

        if (filters == null || filters.isEmpty())
        {
            return "png";
        }
        if (filters.contains(COSName.DCT_DECODE.getName()) || 
            filters.contains(COSName.DCT_DECODE_ABBREVIATION.getName()))
        {
            return "jpg";
        }
        if (filters.contains(COSName.CCITTFAX_DECODE.getName()) ||
            filters.contains(COSName.CCITTFAX_DECODE_ABBREVIATION.getName()))
        {
            return "tiff";
        }
        // JPX and JBIG2 don't exist for inline images
        return "png";        
    }

    /**
     * Output stream that fails when more data is written to it than a maximum length.
     */
    private static final class LimitedOutputStream extends FilterOutputStream
    {
        private final long maxLength;
        private long length;
        private boolean limitExceeded;

        LimitedOutputStream(OutputStream out, long maxLength)
        {
            super(out);
            this.maxLength = maxLength;
        }

        @Override
        public void write(int b) throws IOException
        {
            checkLength(1);
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException
        {
            checkLength(len);
            out.write(b, off, len);
        }

        private void checkLength(int len) throws IOException
        {
            length += len;
            if (length > maxLength)
            {
                limitExceeded = true;
                throw new IOException("Decoded data is longer than " + maxLength + " bytes");
            }
        }

        boolean isLimitExceeded()
        {
            return limitExceeded;
        }
    }
}
