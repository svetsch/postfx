package io.postfx.ui;

import io.postfx.engine.BodyKind;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Default viewer of binary responses: images (PNG, JPEG, GIF, BMP, TIFF...) and PDF documents, with zoom,
 * page navigation for PDFs and "Open externally" (system viewer) for everything else.
 */
public class MediaViewer extends BorderPane {
    private static final double[] ZOOMS = {0.1, 0.25, 0.33, 0.5, 0.67, 0.75, 0.9, 1, 1.25, 1.5, 2, 3, 4, 6, 8};
    /** Upper bound for the size of a rendered PDF page, in pixels. */
    private static final double MAX_RENDER_PIXELS = 7000;
    /** PDFBox documents are not thread safe: loading, rendering and closing all happen on this thread. */
    private static final ExecutorService RENDER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "postfx-pdf-render");
        t.setDaemon(true);
        return t;
    });

    private final Label info = new Label();
    private final Button prev = new Button("‹");
    private final Button next = new Button("›");
    private final TextField pageField = new TextField();
    private final Label pageCount = new Label();
    private final HBox pager;
    private final Button zoomOut = new Button("−");
    private final Button zoomIn = new Button("+");
    private final ToggleButton fit = new ToggleButton("Fit");
    private final Label zoomLabel = new Label();
    private final ImageView view = new ImageView();
    private final StackPane page = new StackPane(view);
    private final Label message = new Label();
    private final ScrollPane scroll = new ScrollPane();
    private final PauseTransition resizeDelay = new PauseTransition(Duration.millis(150));
    private Consumer<String> opener = url -> {};

    private byte[] bytes = new byte[0];
    private String contentType = "";
    private BodyKind kind = BodyKind.TEXT;
    private double zoom = 1;
    /** Scale currently on screen: unticking "Fit" keeps it. */
    private double shownScale = 1;
    private Image image;
    private PDDocument pdf;
    private int pages;
    private int pageIndex;
    /** Incremented on each new content or render request; late results of older ones are dropped. */
    private int generation;

    public MediaViewer() {
        getStyleClass().add("media-viewer");
        prev.setTooltip(new Tooltip("Previous page"));
        next.setTooltip(new Tooltip("Next page"));
        prev.setOnAction(e -> goToPage(pageIndex - 1));
        next.setOnAction(e -> goToPage(pageIndex + 1));
        pageField.setPrefColumnCount(3);
        pageField.setOnAction(e -> {
            try {
                goToPage(Integer.parseInt(pageField.getText().strip()) - 1);
            } catch (NumberFormatException ex) {
                pageField.setText(String.valueOf(pageIndex + 1));
            }
        });
        pageCount.getStyleClass().add("hint");
        pager = new HBox(4, prev, pageField, pageCount, next);
        pager.setAlignment(Pos.CENTER_LEFT);

        zoomOut.setTooltip(new Tooltip("Zoom out (Ctrl + mouse wheel)"));
        zoomIn.setTooltip(new Tooltip("Zoom in (Ctrl + mouse wheel)"));
        fit.setTooltip(new Tooltip("Fit the image in the window / the PDF page to the width"));
        zoomOut.setOnAction(e -> stepZoom(-1));
        zoomIn.setOnAction(e -> stepZoom(1));
        fit.setSelected(true);
        fit.selectedProperty().addListener((o, a, b) -> {
            if (!b && !zoomRequested) zoom = shownScale;
            zoomRequested = false;
            layoutContent(true);
        });
        zoomLabel.getStyleClass().add("hint");
        zoomLabel.setMinWidth(44);
        Button actual = new Button("100%");
        actual.setTooltip(new Tooltip("Actual size"));
        actual.setOnAction(e -> setZoom(1));
        Button open = new Button("Open externally");
        open.setTooltip(new Tooltip("Open the response in the default application of the system"));
        open.setOnAction(e -> openExternally());

        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        info.getStyleClass().add("hint");
        HBox bar = new HBox(8, info, grow, pager, zoomOut, zoomLabel, zoomIn, fit, actual, open);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4));
        setTop(bar);

        view.setPreserveRatio(true);
        view.setSmooth(true);
        page.getStyleClass().add("media-page");
        page.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        message.setWrapText(true);
        message.getStyleClass().add("hint");
        message.setMaxWidth(460);
        VBox holder = new VBox(page, message);
        holder.setAlignment(Pos.CENTER);
        holder.setPadding(new Insets(12));
        StackPane canvas = new StackPane(holder);
        canvas.getStyleClass().add("media-canvas");
        // centre the content while it is smaller than the viewport (scroll bars excluded)
        scroll.viewportBoundsProperty().addListener((o, x, v) -> {
            canvas.setMinWidth(v.getWidth());
            canvas.setMinHeight(v.getHeight());
        });
        scroll.setContent(canvas);
        scroll.setPannable(true);
        scroll.getStyleClass().add("media-scroll");
        setCenter(scroll);

        scroll.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (!e.isShortcutDown() || e.getDeltaY() == 0) return;
            stepZoom(e.getDeltaY() > 0 ? 1 : -1);
            e.consume();
        });
        resizeDelay.setOnFinished(e -> layoutContent(true));
        scroll.viewportBoundsProperty().addListener((o, a, b) -> {
            if (!fit.isSelected() || a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight()) return;
            if (kind == BodyKind.PDF) resizeDelay.playFromStart();
            else layoutContent(false);
        });
        clear();
    }

    /** Used to open a temporary copy of the response in the system viewer. */
    public void setOpener(Consumer<String> opener) {
        this.opener = opener;
    }

    /** Shows an image or a PDF; {@code kind} comes from {@link BodyKind#of}. */
    public void show(byte[] body, String contentType, BodyKind kind) {
        clear();
        this.bytes = body == null ? new byte[0] : body;
        this.contentType = contentType == null ? "" : contentType;
        this.kind = kind;
        fit.setSelected(true);
        zoom = 1;
        if (kind == BodyKind.PDF) loadPdf();
        else if (kind == BodyKind.IMAGE) loadImage();
    }

    /** Forgets the current content (and closes the PDF document). */
    public void clear() {
        generation++;
        closePdf();
        image = null;
        view.setImage(null);
        page.setVisible(false);
        page.setManaged(false);
        bytes = new byte[0];
        kind = BodyKind.TEXT;
        pages = 0;
        pageIndex = 0;
        info.setText("");
        showMessage(null);
        updateControls();
    }

    // ------------------------------------------------------------------ images

    private void loadImage() {
        String format = BodyKind.extension(contentType, bytes).toUpperCase();
        Image img = new Image(new ByteArrayInputStream(bytes));
        if (img.isError() || img.getWidth() <= 0) {
            img = null;
            try {
                // TIFF and other formats JavaFX does not read itself
                BufferedImage bi = ImageIO.read(new ByteArrayInputStream(bytes));
                if (bi != null) img = toFx(bi);
            } catch (Exception ignored) {
                // not readable either
            }
        }
        if (img == null) {
            info.setText(format + " · " + ResponseView.humanSize(bytes.length));
            showMessage("This image format (" + (contentType.isBlank() ? format : contentType) + ") cannot be shown here. "
                    + "Use \"Open externally\" to view it with the default application.");
            updateControls();
            return;
        }
        image = img;
        view.setImage(img);
        info.setText(format + " · " + (int) img.getWidth() + " × " + (int) img.getHeight() + " px · " + ResponseView.humanSize(bytes.length));
        page.setVisible(true);
        page.setManaged(true);
        layoutContent(true);
    }

    // ------------------------------------------------------------------ PDF

    private void loadPdf() {
        int gen = generation;
        byte[] data = bytes;
        info.setText("PDF · " + ResponseView.humanSize(data.length));
        showMessage("Opening the PDF…");
        RENDER.submit(() -> {
            PDDocument doc;
            String error = null;
            try {
                doc = Loader.loadPDF(data);
            } catch (InvalidPasswordException e) {
                doc = null;
                error = "This PDF is protected by a password. Use \"Open externally\" to view it.";
            } catch (Throwable e) {
                doc = null;
                error = "The PDF could not be read: " + e.getMessage();
            }
            PDDocument loaded = doc;
            String err = error;
            Platform.runLater(() -> {
                if (gen != generation) {
                    closeLater(loaded);
                    return;
                }
                if (loaded == null) {
                    showMessage(err);
                    updateControls();
                    return;
                }
                pdf = loaded;
                pages = loaded.getNumberOfPages();
                info.setText("PDF · " + pages + (pages == 1 ? " page" : " pages") + " · " + ResponseView.humanSize(data.length));
                if (pages == 0) showMessage("The PDF has no pages.");
                else goToPage(0);
            });
        });
    }

    private void goToPage(int index) {
        if (pdf == null || pages == 0) return;
        pageIndex = Math.max(0, Math.min(pages - 1, index));
        scroll.setVvalue(0);
        layoutContent(true);
    }

    /** Page size in points (1/72 inch), rotation applied. */
    private double[] pageSize(int index) {
        try {
            PDPage p = pdf.getPage(index);
            PDRectangle box = p.getCropBox();
            boolean rotated = p.getRotation() % 180 != 0;
            return rotated ? new double[]{box.getHeight(), box.getWidth()} : new double[]{box.getWidth(), box.getHeight()};
        } catch (Exception e) {
            return new double[]{612, 792};
        }
    }

    private void renderPage() {
        PDDocument doc = pdf;
        int index = pageIndex;
        double[] size = pageSize(index);
        double scale = effectiveScale();
        double outputScale = getScene() != null && getScene().getWindow() != null ? getScene().getWindow().getOutputScaleX() : 1;
        double pixelScale = Math.min(scale * outputScale, MAX_RENDER_PIXELS / Math.max(size[0], size[1]));
        float dpi = (float) (72 * pixelScale);
        view.setFitWidth(size[0] * scale);
        view.setFitHeight(size[1] * scale);
        page.setVisible(true);
        page.setManaged(true);
        int gen = ++generation;
        RENDER.submit(() -> {
            WritableImage img = null;
            String error = null;
            try {
                BufferedImage bi = new PDFRenderer(doc).renderImageWithDPI(index, dpi, ImageType.RGB);
                img = toFx(bi);
            } catch (Throwable e) {
                error = "Page " + (index + 1) + " could not be rendered: " + e.getMessage();
            }
            WritableImage rendered = img;
            String err = error;
            Platform.runLater(() -> {
                if (gen != generation) return;
                view.setImage(rendered);
                showMessage(err);
            });
        });
    }

    private void closePdf() {
        PDDocument doc = pdf;
        pdf = null;
        closeLater(doc);
    }

    private static void closeLater(PDDocument doc) {
        if (doc == null) return;
        RENDER.submit(() -> {
            try {
                doc.close();
            } catch (Exception ignored) {
                // nothing to do
            }
        });
    }

    // ------------------------------------------------------------------ zoom and layout

    /** Display scale: chosen zoom, or the "fit" scale (images are never enlarged to fit, PDFs fit the width). */
    private double effectiveScale() {
        if (!fit.isSelected()) return zoom;
        double vw = Math.max(50, scroll.getViewportBounds().getWidth() - 28);
        double vh = Math.max(50, scroll.getViewportBounds().getHeight() - 28);
        if (kind == BodyKind.PDF && pdf != null && pages > 0) return vw / pageSize(pageIndex)[0];
        if (image != null) return Math.min(1, Math.min(vw / image.getWidth(), vh / image.getHeight()));
        return 1;
    }

    private void stepZoom(int direction) {
        if (image == null && pdf == null) return;
        double current = effectiveScale();
        double target = current;
        if (direction > 0) {
            for (double z : ZOOMS) if (z > current + 0.001) { target = z; break; }
        } else {
            for (int i = ZOOMS.length - 1; i >= 0; i--) if (ZOOMS[i] < current - 0.001) { target = ZOOMS[i]; break; }
        }
        setZoom(target);
    }

    private boolean zoomRequested;

    private void setZoom(double z) {
        zoom = z;
        if (fit.isSelected()) {
            zoomRequested = true;
            fit.setSelected(false); // the listener lays out with the zoom set above
        } else {
            layoutContent(true);
        }
    }

    /** Applies the scale; {@code rerender}: render the PDF page again for the new size. */
    private void layoutContent(boolean rerender) {
        if (image != null) {
            double s = effectiveScale();
            view.setFitWidth(image.getWidth() * s);
            view.setFitHeight(image.getHeight() * s);
        } else if (pdf != null && pages > 0 && rerender) {
            renderPage();
        }
        updateControls();
    }

    private void updateControls() {
        boolean hasPdf = pdf != null && pages > 0;
        boolean hasContent = image != null || hasPdf;
        pager.setVisible(hasPdf && pages > 1);
        pager.setManaged(hasPdf && pages > 1);
        pageField.setText(String.valueOf(pageIndex + 1));
        pageCount.setText("/ " + pages);
        prev.setDisable(pageIndex <= 0);
        next.setDisable(pageIndex >= pages - 1);
        for (var n : new javafx.scene.Node[]{zoomOut, zoomIn, fit, zoomLabel}) n.setDisable(!hasContent);
        shownScale = effectiveScale();
        zoomLabel.setText(hasContent ? Math.round(shownScale * 100) + "%" : "");
    }

    private void showMessage(String text) {
        message.setText(text == null ? "" : text);
        message.setVisible(text != null);
        message.setManaged(text != null);
    }

    // ------------------------------------------------------------------ helpers

    private void openExternally() {
        if (bytes.length == 0) return;
        try {
            Path f = Files.createTempFile("postfx-response-", "." + BodyKind.extension(contentType, bytes));
            Files.write(f, bytes);
            f.toFile().deleteOnExit();
            opener.accept(f.toUri().toString());
        } catch (Exception e) {
            Dialogs.error("Could not open the response", e.getMessage());
        }
    }

    /** AWT image → JavaFX image (no javafx-swing dependency). */
    static WritableImage toFx(BufferedImage bi) {
        int w = bi.getWidth();
        int h = bi.getHeight();
        int[] argb = bi.getRGB(0, 0, w, h, null, 0, w);
        WritableImage img = new WritableImage(w, h);
        img.getPixelWriter().setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), argb, 0, w);
        return img;
    }
}
