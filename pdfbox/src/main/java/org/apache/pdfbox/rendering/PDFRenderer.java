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
package org.apache.pdfbox.rendering;

import java.awt.Color;
import java.awt.DisplayMode;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentGroup;
import org.apache.pdfbox.pdmodel.graphics.optionalcontent.PDOptionalContentProperties;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.interactive.annotation.AnnotationFilter;

/**
 * Renders a PDF document to an AWT BufferedImage.
 * This class may be overridden in order to perform custom rendering.
 *
 * @author John Hewson
 */
public class PDFRenderer
{
    private static final Logger LOG = LogManager.getLogger(PDFRenderer.class);

    protected final PDDocument document;
    // TODO keep rendering state such as caches here
    
    /**
    * Default annotations filter, returns all annotations
    */
    private AnnotationFilter annotationFilter = annotation -> true;

    private boolean subsamplingAllowed = false;
    private boolean hintingEnabled = false;

    private RenderDestination defaultDestination;

    private RenderingHints renderingHints = null;

    private BufferedImage pageImage;

    private float imageDownscalingOptimizationThreshold = 0.5f;

    private boolean scaledImageCacheEnabled = false;

    private long scaledImageCacheMaxBytes = 64L * 1024 * 1024;

    private ScaledImageCache scaledImageCache;

    private final PDPageTree pageTree;

    /**
     * Creates a new PDFRenderer.
     * @param document the document to render
     */
    public PDFRenderer(PDDocument document)
    {
        this.document = document;
        this.pageTree = document.getPages();
    }

    /**
     * Return the AnnotationFilter.
     * 
     * @return the AnnotationFilter
     */
    public AnnotationFilter getAnnotationsFilter()
    {
        return annotationFilter;
    }

    /**
     * Set the AnnotationFilter.
     * 
     * <p>Allows to only render annotation accepted by the filter.
     * 
     * @param annotationsFilter the AnnotationFilter
     */
    public void setAnnotationsFilter(AnnotationFilter annotationsFilter)
    {
        this.annotationFilter = annotationsFilter;
    }

    /**
     * Value indicating if the renderer is allowed to subsample images before drawing, according to
     * image dimensions and requested scale.
     *
     * Subsampling may be faster and less memory-intensive in some cases, but it may also lead to
     * loss of quality, especially in images with high spatial frequency.
     *
     * @return true if subsampling of images is allowed, false otherwise.
     */
    public boolean isSubsamplingAllowed()
    {
        return subsamplingAllowed;
    }

    /**
     * Sets a value instructing the renderer whether it is allowed to subsample images before
     * drawing. The subsampling frequency is determined according to image size and requested scale.
     *
     * Subsampling may be faster and less memory-intensive in some cases, but it may also lead to
     * loss of quality, especially in images with high spatial frequency.
     *
     * @param subsamplingAllowed The new value indicating if subsampling is allowed.
     */
    public void setSubsamplingAllowed(boolean subsamplingAllowed)
    {
        this.subsamplingAllowed = subsamplingAllowed;
    }

    /**
     * Value indicating whether the renderer grid-fits (hints) TrueType glyph outlines by running the
     * font's bytecode instructions at the size the glyph is drawn at. Hinting is off by default.
     *
     * @return true if TrueType hinting is enabled, false otherwise.
     */
    public boolean isHintingEnabled()
    {
        return hintingEnabled;
    }

    /**
     * Sets a value instructing the renderer whether to grid-fit (hint) TrueType glyph outlines by
     * running the font's bytecode instructions at the size the glyph is drawn at. Only embedded
     * TrueType outline fonts are affected; other fonts render as before. Hinting is off by default.
     *
     * @param hintingEnabled The new value indicating if TrueType hinting is enabled.
     */
    public void setHintingEnabled(boolean hintingEnabled)
    {
        this.hintingEnabled = hintingEnabled;
    }

    /**
     * @return the defaultDestination
     */
    public RenderDestination getDefaultDestination()
    {
        return defaultDestination;
    }

    /**
     * @param defaultDestination the defaultDestination to set
     */
    public void setDefaultDestination(RenderDestination defaultDestination)
    {
        this.defaultDestination = defaultDestination;
    }

    /**
     * Get the rendering hints.
     *
     * @return the rendering hints or null if none are set.
     */
    public RenderingHints getRenderingHints()
    {
        return renderingHints;
    }

    /**
     * Set the rendering hints. Use this to influence rendering quality and speed. If you don't set them yourself or
     * pass null, PDFBox will decide <b><u>at runtime</u></b> depending on the destination.
     *
     * @param renderingHints rendering hints to be used to influence rendering quality and speed
     */
    public void setRenderingHints(RenderingHints renderingHints)
    {
        this.renderingHints = renderingHints;
    }

    /**
     *
     * @return get the image downscaling optimization threshold. See
     * {@link #getImageDownscalingOptimizationThreshold()} for details.
     */
    public float getImageDownscalingOptimizationThreshold()
    {
        return imageDownscalingOptimizationThreshold;
    }

    /**
     * Set the image downscaling optimization threshold. This must be a value between 0 and 1. When rendering downscaled
     * images and rendering hints are set to bicubic+quality and the scaling is smaller than the threshold, a more
     * quality-optimized but slower method will be used. The default is 0.5 which is a good compromise.
     *
     * @param imageDownscalingOptimizationThreshold image downscaling optimization threshold
     */
    public void setImageDownscalingOptimizationThreshold(float imageDownscalingOptimizationThreshold)
    {
        this.imageDownscalingOptimizationThreshold = imageDownscalingOptimizationThreshold;
    }

    /**
     * Returns whether downscaled images are cached between pages. See
     * {@link #setScaledImageCacheEnabled(boolean)} for details.
     *
     * @return true if downscaled images are cached
     */
    public boolean isScaledImageCacheEnabled()
    {
        return scaledImageCacheEnabled;
    }

    /**
     * Enables or disables caching of downscaled images. When an image XObject is drawn with the
     * quality-optimized downscaling (see {@link #setImageDownscalingOptimizationThreshold(float)}),
     * the downscaled image is kept and reused when the same image is drawn again at the same device
     * size, e.g. a logo or background that appears on every page rendered at the same resolution.
     * The downscaling itself is still done by
     * {@link #getScaledImage(PDImage, BufferedImage, int, int)}, so the rendering result is identical
     * to the uncached result. Images whose pixels may depend on where they are drawn, e.g. stencil
     * masks, inline images, images drawn with a transfer function or images whose color space
     * depends on the page resources, are not cached, and nothing is cached when subsampling is
     * allowed. Rendering at a different resolution only results in a cache miss. The cache is
     * bounded, see {@link #setScaledImageCacheMaxBytes(long)}. The default is false.
     * <p>
     * The cache doesn't notice changes of the document. If you modify the document after
     * rendering, e.g. replace the data or the color space of an image, disable and enable the cache
     * again, or use a new renderer.
     *
     * @param scaledImageCacheEnabled true to cache downscaled images
     */
    public void setScaledImageCacheEnabled(boolean scaledImageCacheEnabled)
    {
        this.scaledImageCacheEnabled = scaledImageCacheEnabled;
        if (!scaledImageCacheEnabled)
        {
            scaledImageCache = null;
        }
    }

    /**
     * Returns the maximum size of the downscaled image cache in bytes.
     *
     * @return the maximum size in bytes
     */
    public long getScaledImageCacheMaxBytes()
    {
        return scaledImageCacheMaxBytes;
    }

    /**
     * Sets the maximum size of the downscaled image cache in bytes, counted as 4 bytes per pixel.
     * When the limit is exceeded, the least recently used images are removed. The default is 64 MB.
     *
     * @param scaledImageCacheMaxBytes the maximum size in bytes
     */
    public void setScaledImageCacheMaxBytes(long scaledImageCacheMaxBytes)
    {
        this.scaledImageCacheMaxBytes = scaledImageCacheMaxBytes;
        scaledImageCache = null;
    }

    /**
     * Returns the downscaled image cache, or null if caching is disabled.
     */
    ScaledImageCache getScaledImageCache()
    {
        if (!scaledImageCacheEnabled)
        {
            return null;
        }
        if (scaledImageCache == null)
        {
            scaledImageCache = new ScaledImageCache(scaledImageCacheMaxBytes);
        }
        return scaledImageCache;
    }

    /**
     * Returns the given page as an RGB image at 72 DPI
     * @param pageIndex the zero-based index of the page to be converted.
     * @return the rendered page image
     * @throws IOException if the PDF cannot be read
     * @throws IllegalStateException if the requested index isn't found or doesn't point to a valid
     * page dictionary
     * @throws IndexOutOfBoundsException if the requested index is higher than the page count
     */
    public BufferedImage renderImage(int pageIndex) throws IOException
    {
        return renderImage(pageIndex, 1);
    }

    /**
     * Returns the given page as an RGB image at the given scale.
     * A scale of 1 will render at 72 DPI.
     * @param pageIndex the zero-based index of the page to be converted
     * @param scale the scaling factor, where 1 = 72 DPI
     * @return the rendered page image
     * @throws IOException if the PDF cannot be read
     * @throws IllegalStateException if the requested index isn't found or doesn't point to a valid
     * page dictionary
     * @throws IndexOutOfBoundsException if the requested index is higher than the page count
     */
    public BufferedImage renderImage(int pageIndex, float scale) throws IOException
    {
        return renderImage(pageIndex, scale, ImageType.RGB);
    }

    /**
     * Returns the given page as an RGB image at the given DPI.
     * @param pageIndex the zero-based index of the page to be converted
     * @param dpi the DPI (dots per inch) to render at
     * @return the rendered page image
     * @throws IOException if the PDF cannot be read
     * @throws IllegalStateException if the requested index isn't found or doesn't point to a valid
     * page dictionary
     * @throws IndexOutOfBoundsException if the requested index is higher than the page count
     */
    public BufferedImage renderImageWithDPI(int pageIndex, float dpi) throws IOException
    {
        return renderImage(pageIndex, dpi / 72f, ImageType.RGB);
    }

    /**
     * Returns the given page as an RGB image at the given DPI.
     * @param pageIndex the zero-based index of the page to be converted
     * @param dpi the DPI (dots per inch) to render at
     * @param imageType the type of image to return
     * @return the rendered page image
     * @throws IOException if the PDF cannot be read
     * @throws IllegalStateException if the requested index isn't found or doesn't point to a valid
     * page dictionary
     * @throws IndexOutOfBoundsException if the requested index is higher than the page count
     */
    public BufferedImage renderImageWithDPI(int pageIndex, float dpi, ImageType imageType)
            throws IOException
    {
        return renderImage(pageIndex, dpi / 72f, imageType);
    }

    /**
     * Returns the given page as an RGB or ARGB image at the given scale.
     * @param pageIndex the zero-based index of the page to be converted
     * @param scale the scaling factor, where 1 = 72 DPI
     * @param imageType the type of image to return
     * @return the rendered page image
     * @throws IOException if the PDF cannot be read
     * @throws IllegalStateException if the requested index isn't found or doesn't point to a valid
     * page dictionary
     * @throws IndexOutOfBoundsException if the requested index is higher than the page count
     */
    public BufferedImage renderImage(int pageIndex, float scale, ImageType imageType)
            throws IOException
    {
        return renderImage(pageIndex, scale, imageType, 
                           defaultDestination == null ? RenderDestination.EXPORT : defaultDestination);
    }

    /**
     * Returns the given page as an RGB or ARGB image at the given scale.
     * @param pageIndex the zero-based index of the page to be converted
     * @param scale the scaling factor, where 1 = 72 DPI
     * @param imageType the type of image to return
     * @param destination controlling visibility of optional content groups
     * @return the rendered page image
     * @throws IOException if the PDF cannot be read
     * @throws IllegalStateException if the requested index isn't found or doesn't point to a valid
     * page dictionary
     * @throws IndexOutOfBoundsException if the requested index is higher than the page count
     */
    public BufferedImage renderImage(int pageIndex, float scale, ImageType imageType, RenderDestination destination)
            throws IOException
    {
        PDPage page = pageTree.get(pageIndex);

        PDRectangle cropBox = page.getCropBox();
        float widthPt = cropBox.getWidth();
        float heightPt = cropBox.getHeight();

        // PDFBOX-4306 avoid single blank pixel line on the right or on the bottom
        int widthPx = (int) Math.max(Math.floor(widthPt * scale), 1);
        int heightPx = (int) Math.max(Math.floor(heightPt * scale), 1);

        // PDFBOX-4518 the maximum size (w*h) of a buffered image is limited to Integer.MAX_VALUE
        if ((long) widthPx * (long) heightPx > Integer.MAX_VALUE)
        {
            throw new IOException("Maximum size of image exceeded (w * h * scale ^ 2) = "//
                    + widthPt + " * " + heightPt + " * " + scale + " ^ 2 > " + Integer.MAX_VALUE);
        }

        int rotationAngle = page.getRotation();

        int bimType;
        if (imageType != ImageType.ARGB && hasBlendMode(page))
        {
            // PDFBOX-4095: if the PDF has blending on the top level, draw on transparent background
            // Inspired from PDF.js: if a PDF page uses any blend modes other than Normal, 
            // PDF.js renders everything on a fully transparent RGBA canvas. 
            // Finally when the page has been rendered, PDF.js draws the RGBA canvas on a white canvas.
            bimType = BufferedImage.TYPE_INT_ARGB;
        }
        else
        {
            bimType = imageType.toBufferedImageType();
        }

        // swap width and height
        BufferedImage image;
        if (rotationAngle == 90 || rotationAngle == 270)
        {
            image = new BufferedImage(heightPx, widthPx, bimType);
        }
        else
        {
            image = new BufferedImage(widthPx, heightPx, bimType);
        }

        pageImage = image;

        // use a transparent background if the image type supports alpha
        Graphics2D g = image.createGraphics();
        try
        {
            if (image.getType() == BufferedImage.TYPE_INT_ARGB)
            {
                g.setBackground(new Color(0, 0, 0, 0));
            }
            else
            {
                g.setBackground(Color.WHITE);
            }
            g.clearRect(0, 0, image.getWidth(), image.getHeight());

            transform(g, page.getRotation(), cropBox, scale, scale);

            // the end-user may provide a custom PageDrawer
            RenderingHints actualRenderingHints
                    = renderingHints == null ? createDefaultRenderingHints(g) : renderingHints;
            PageDrawerParameters parameters
                    = new PageDrawerParameters(this, page, subsamplingAllowed, hintingEnabled, destination,
                            actualRenderingHints, imageDownscalingOptimizationThreshold);
            PageDrawer drawer = createPageDrawer(parameters);
            drawer.drawPage(g, cropBox);
        }
        finally
        {
            g.dispose();
        }

        if (image.getType() != imageType.toBufferedImageType())
        {
            // PDFBOX-4095: draw temporary transparent image on white background
            BufferedImage newImage = 
                    new BufferedImage(image.getWidth(), image.getHeight(), imageType.toBufferedImageType());
            Graphics2D dstGraphics = newImage.createGraphics();
            dstGraphics.setBackground(Color.WHITE);
            dstGraphics.clearRect(0, 0, image.getWidth(), image.getHeight());
            dstGraphics.drawImage(image, 0, 0, null);
            dstGraphics.dispose();
            image = newImage;
        }

        return image;
    }

    /**
     * Renders a given page to an AWT Graphics2D instance at 72 DPI.
     * <p>
     * Read {@link #renderPageToGraphics(int, java.awt.Graphics2D, float, float, org.apache.pdfbox.rendering.RenderDestination) renderPageToGraphics(int, Graphics2D, float, float, RenderDestination)}
     * before using this.
     *
     * @param pageIndex the zero-based index of the page to be converted
     * @param graphics the Graphics2D on which to draw the page
     * @throws IOException if the PDF cannot be read
     */
    public void renderPageToGraphics(int pageIndex, Graphics2D graphics) throws IOException
    {
        renderPageToGraphics(pageIndex, graphics, 1);
    }

    /**
     * Renders a given page to an AWT Graphics2D instance.
     * <p>
     * Read {@link #renderPageToGraphics(int, java.awt.Graphics2D, float, float, org.apache.pdfbox.rendering.RenderDestination) renderPageToGraphics(int, Graphics2D, float, float, RenderDestination)}
     * before using this.
     *
     * @param pageIndex the zero-based index of the page to be converted
     * @param graphics the Graphics2D on which to draw the page
     * @param scale the scaling factor, where 1 = 72 DPI
     * @throws IOException if the PDF cannot be read
     */
    public void renderPageToGraphics(int pageIndex, Graphics2D graphics, float scale)
            throws IOException
    {
        renderPageToGraphics(pageIndex, graphics, scale, scale);
    }

    /**
     * Renders a given page to an AWT Graphics2D instance.
     * <p>
     * Read {@link #renderPageToGraphics(int, java.awt.Graphics2D, float, float, org.apache.pdfbox.rendering.RenderDestination) renderPageToGraphics(int, Graphics2D, float, float, RenderDestination)}
     * before using this.
     *
     * @param pageIndex the zero-based index of the page to be converted
     * @param graphics the Graphics2D on which to draw the page
     * @param scaleX the scale to draw the page at for the x-axis, where 1 = 72 DPI
     * @param scaleY the scale to draw the page at for the y-axis, where 1 = 72 DPI
     * @throws IOException if the PDF cannot be read
     */
    public void renderPageToGraphics(int pageIndex, Graphics2D graphics, float scaleX, float scaleY)
            throws IOException
    {
        renderPageToGraphics(pageIndex, graphics, scaleX, scaleY, 
                             defaultDestination == null ? RenderDestination.VIEW : defaultDestination);
    }

    /**
     * Renders a given page to an AWT Graphics2D instance.
     * <p>
     * Known problems:
     * <ul>
     * <li>rendering of PDF files with transparencies is not supported on Ubuntu, see
     * <a href="https://issues.apache.org/jira/browse/PDFBOX-4581">PDFBOX-4581</a> and
     * <a href="https://bugs.openjdk.java.net/browse/JDK-6689349">JDK-6689349</a>. Rendering will
     * not abort, but the pages will be rendered incorrectly.</li>
     * <li>Clipping the Graphics2D will not work properly, see
     * <a href="https://issues.apache.org/jira/browse/PDFBOX-4583">PDFBOX-4583</a>.</li>
     * </ul>
     * If you encounter these problems, then you should render into an image by using the
     * {@link #renderImage(int) renderImage} methods.
     * 
     * @param pageIndex the zero-based index of the page to be converted
     * @param graphics the Graphics2D on which to draw the page
     * @param scaleX the scale to draw the page at for the x-axis, where 1 = 72 DPI
     * @param scaleY the scale to draw the page at for the y-axis, where 1 = 72 DPI
     * @param destination controlling visibility of optional content groups
     * @throws IOException if the PDF cannot be read
     * @throws IllegalStateException if the requested index isn't found or doesn't point to a valid
     * page dictionary
     * @throws IndexOutOfBoundsException if the requested index is higher than the page count
     */
    public void renderPageToGraphics(int pageIndex, Graphics2D graphics, float scaleX, float scaleY, RenderDestination destination)
            throws IOException
    {
        PDPage page = pageTree.get(pageIndex);
        // TODO need width/height calculations? should these be in PageDrawer?

        PDRectangle cropBox = page.getCropBox();
        transform(graphics, page.getRotation(), cropBox, scaleX, scaleY);
        graphics.clearRect(0, 0, (int) cropBox.getWidth(), (int) cropBox.getHeight());

        // the end-user may provide a custom PageDrawer
        RenderingHints actualRenderingHints =
                renderingHints == null ? createDefaultRenderingHints(graphics) : renderingHints;
        PageDrawerParameters parameters =
                new PageDrawerParameters(this, page, subsamplingAllowed, hintingEnabled, destination,
                        actualRenderingHints, imageDownscalingOptimizationThreshold);
        PageDrawer drawer = createPageDrawer(parameters);
        drawer.drawPage(graphics, cropBox);
    }

    /**
     * Indicates whether an optional content group is enabled.
     * @param group the group
     * @return true if the group is enabled
     */
    public boolean isGroupEnabled(PDOptionalContentGroup group)
    {
        PDOptionalContentProperties ocProperties = document.getDocumentCatalog().getOCProperties();
        return ocProperties == null || ocProperties.isGroupEnabled(group);
    }

    // scale rotate translate
    private void transform(Graphics2D graphics, int rotationAngle, PDRectangle cropBox, float scaleX, float scaleY)
    {
        graphics.scale(scaleX, scaleY);

        // TODO should we be passing the scale to PageDrawer rather than messing with Graphics?
        if (rotationAngle != 0)
        {
            float translateX = 0;
            float translateY = 0;
            switch (rotationAngle)
            {
                case 90:
                    translateX = cropBox.getHeight();
                    break;
                case 270:
                    translateY = cropBox.getWidth();
                    break;
                case 180:
                    translateX = cropBox.getWidth();
                    translateY = cropBox.getHeight();
                    break;
                default:
                    break;
            }
            graphics.translate(translateX, translateY);
            graphics.rotate(Math.toRadians(rotationAngle));
        }
    }

    private boolean isBitonal(Graphics2D graphics)
    {
        GraphicsConfiguration deviceConfiguration = graphics.getDeviceConfiguration();
        if (deviceConfiguration == null)
        {
            return false;
        }
        GraphicsDevice device = deviceConfiguration.getDevice();
        if (device == null)
        {
            return false;
        }
        DisplayMode displayMode = device.getDisplayMode();
        if (displayMode == null)
        {
            return false;
        }
        return displayMode.getBitDepth() == 1;
    }

    private RenderingHints createDefaultRenderingHints(Graphics2D graphics)
    {
        boolean isBitonal = isBitonal(graphics);
        RenderingHints r = new RenderingHints(null);
        r.put(RenderingHints.KEY_INTERPOLATION, isBitonal ?
                RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR :
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        r.put(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        r.put(RenderingHints.KEY_ANTIALIASING, isBitonal ?
                                        RenderingHints.VALUE_ANTIALIAS_OFF :
                                        RenderingHints.VALUE_ANTIALIAS_ON);
        return r;
    }

    /**
     * Returns a new PageDrawer instance, using the given parameters. May be overridden.
     * 
     * @param parameters parameters to be used when creating the PageDrawer instance
     * @return a new PageDrawer instance.
     */
    protected PageDrawer createPageDrawer(PageDrawerParameters parameters)
    {
        PageDrawer pageDrawer = new PageDrawer(parameters);
        pageDrawer.setAnnotationFilter(annotationFilter);
        return pageDrawer;
    }

    /**
     * Returns a downscaled version of an image that is drawn much smaller than its size. This is
     * called by the {@link PageDrawer} only when quality rendering and bicubic interpolation are
     * set and the scaling is below the {@link #getImageDownscalingOptimizationThreshold() image
     * downscaling optimization threshold}. The default implementation calls
     * {@link Image#getScaledInstance(int, int, int)} with {@link Image#SCALE_SMOOTH}, which gives
     * good quality but is slow. Override this method if you want to use your own strategy, e.g. to
     * cache the result when the same image is drawn on several pages. If the
     * {@link #setScaledImageCacheEnabled(boolean) cache} is enabled, the result may be reused, so it
     * should depend only on the parameters, and the returned image should not be modified
     * afterwards.
     *
     * <p>
     * Be aware that the image may differ from the image of the PDImage, e.g. because of
     * subsampling, because a stencil mask was filled with the current non-stroking color, or
     * because a transfer function from the graphics state was applied.
     *
     * @param pdImage the PDImage to be drawn
     * @param image the image to be scaled, as it would be drawn without scaling
     * @param width the target width in device pixels, at least 1
     * @param height the target height in device pixels, at least 1
     * @return the scaled image, with the given width and height
     */
    protected Image getScaledImage(PDImage pdImage, BufferedImage image, int width, int height)
    {
        return image.getScaledInstance(width, height, Image.SCALE_SMOOTH);
    }

    private boolean hasBlendMode(PDPage page)
    {
        // check the page resources and the resources of nested form XObjects
        return hasBlendMode(page.getResources(), new HashSet<>());
    }

    /**
     * Checks whether the given resources, or the resources of any form XObject reachable from
     * them, contain an extended graphics state with a blend mode other than Normal.
     * Blend modes are often set inside form XObjects (e.g. artwork placed into a layout), so
     * checking only the page level resources is not enough: a blend mode like ColorBurn or
     * Multiply applied to an opaque white backdrop would make the content disappear.
     *
     * @param resources the resources to check, may be null.
     * @param visited the resource dictionaries that have already been checked, to avoid endless
     * recursion for self-referencing forms.
     * @return true if a blend mode other than Normal was found.
     */
    private boolean hasBlendMode(PDResources resources, Set<COSDictionary> visited)
    {
        if (resources == null || !visited.add(resources.getCOSObject()))
        {
            return false;
        }
        for (COSName name : resources.getExtGStateNames())
        {
            PDExtendedGraphicsState extGState = resources.getExtGState(name);
            if (extGState != null)
            {
                // extGState null can happen if key exists but no value 
                // see PDFBOX-3950-23EGDHXSBBYQLKYOKGZUOVYVNE675PRD.pdf
                BlendMode blendMode = extGState.getBlendMode();
                if (blendMode != BlendMode.NORMAL)
                {
                    return true;
                }
            }
        }
        for (COSName name : resources.getXObjectNames())
        {
            if (resources.isImageXObject(name))
            {
                // avoid creating image XObjects, they can't have resources
                continue;
            }
            PDXObject xObject;
            try
            {
                xObject = resources.getXObject(name);
            }
            catch (IOException ex)
            {
                // broken XObject, will be reported again when the page is drawn
                LOG.debug("Can't check XObject {} for blend modes", name, ex);
                continue;
            }
            if (xObject instanceof PDFormXObject
                    && hasBlendMode(((PDFormXObject) xObject).getResources(), visited))
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the image to which the current page is being rendered.
     * May be null if the page is rendered to a Graphics2D object
     * instead of a BufferedImage.
     */
    BufferedImage getPageImage()
    {
        return pageImage;
    }

}
