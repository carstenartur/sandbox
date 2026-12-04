/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 *
 * This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License 2.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.ui.helper.views;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.eclipse.compare.CompareConfiguration;
import org.eclipse.compare.IStreamContentAccessor;
import org.eclipse.compare.ITypedElement;
import org.eclipse.compare.contentmergeviewer.TextMergeViewer;
import org.eclipse.compare.structuremergeviewer.DiffNode;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swtbot.eclipse.finder.SWTWorkbenchBot;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.results.Result;
import org.eclipse.swtbot.swt.finder.utils.SWTUtils;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises native screenshot readiness across real SWT event turns. */
class PinnedFilePreviewCaptureSWTBotTest {

    @Test
    @SuppressWarnings("nls")
    void captureRepaintsCompareConnectorsAfterPositioningSourcePanes(@TempDir Path temporary) {
        Display display = Display.getDefault();
        Shell[] shell = new Shell[1];
        Canvas[] connector = new Canvas[1];
        Rectangle[] area = new Rectangle[1];
        Rectangle[] connectorArea = new Rectangle[1];
        boolean[] repainted = { false };
        display.syncExec(() -> {
            shell[0] = new Shell(display);
            shell[0].setLayout(new FillLayout());
            Rectangle monitor = shell[0].getMonitor().getClientArea();
            int margin = 30;
            shell[0].setBounds(monitor.x + margin, monitor.y + margin,
                    Math.min(1_200, monitor.width - 2 * margin), Math.min(600, monitor.height - 2 * margin));
            var viewer = new PreviewCompareViewer(shell[0]);
            String before = "header\n".repeat(30) + "@Rule\n" + "following line\n".repeat(80);
            viewer.setInput(new DiffNode(new PreviewText(before), new PreviewText(before.replace("@Rule", "@RegisterExtension"))));
            shell[0].open();
            shell[0].layout(true, true);
            connector[0] = viewer.connector();
            // The real viewer initially focuses a source pane; its native caret can blink
            // between captures even when every comparison viewport is already stable.
            assertTrue(connector[0].setFocus(), "Capture the comparison without a blinking source caret");
            area[0] = display.map(shell[0], null, shell[0].getClientArea());
            connectorArea[0] = display.map(connector[0], shell[0], connector[0].getClientArea());
        });
        try {
            var bot = new SWTWorkbenchBot();
            Path image = temporary.resolve("compare-connectors.png");
            PinnedFilePreviewDriver.capture(new SWTBotShell(shell[0]), bot, image, () ->
                    PinnedFilePreviewDriver.showVisibleDiff(shell[0], "@Rule", "@RegisterExtension"));
            // Direct StyledText scrolling does not invalidate TextMergeViewer's separate
            // connector Canvas. A completed capture must already match its next real paint.
            display.syncExec(() -> {
                connector[0].addPaintListener(event -> repainted[0] = true);
                connector[0].redraw();
            });
            bot.waitUntil(new DefaultCondition() {
                @Override public boolean test() {
                    return UIThreadRunnable.syncExec(display, (Result<Boolean>) () -> repainted[0]);
                }
                @Override public String getFailureMessage() {
                    return "The real TextMergeViewer connector must repaint before comparing the capture";
                }
            });
            Path reference = temporary.resolve("repainted-connectors.png");
            display.syncExec(() -> assertTrue(SWTUtils.captureScreenshot(reference.toString(), area[0])));
            assertArrayEquals(pixels(new ImageData(reference.toString()), connectorArea[0]),
                    pixels(new ImageData(image.toString()), connectorArea[0]),
                    "The captured connectors must follow the positioned source lines, not their previous scroll positions");
        } finally {
            display.syncExec(() -> shell[0].dispose());
        }
    }

    private static int[] pixels(ImageData image, Rectangle area) {
        int[] pixels = new int[area.width * area.height];
        for (int y = 0; y < area.height; y++) {
            image.getPixels(area.x, area.y + y, area.width, pixels, y * area.width);
        }
        return pixels;
    }

    private static final class PreviewCompareViewer extends TextMergeViewer {
        PreviewCompareViewer(Shell shell) {
            super(shell, new CompareConfiguration());
        }

        Canvas connector() {
            return (Canvas) getCenterControl();
        }
    }

    private record PreviewText(String content) implements ITypedElement, IStreamContentAccessor {
        @Override public String getName() { return "Preview.java"; } //$NON-NLS-1$
        @Override public String getType() { return ITypedElement.TEXT_TYPE; }
        @Override public Image getImage() { return null; }
        @Override public InputStream getContents() {
            return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void captureWaitsForLateComparePaintingWithoutViewportChanges(@TempDir Path temporary) {
        Display display = Display.getDefault();
        Shell[] shell = new Shell[1];
        Canvas[] connector = new Canvas[1];
        Point[] pixel = new Point[1];
        RGB[] expected = new RGB[1];
        boolean[] blue = { false };
        boolean[] paintedBlue = { false };
        int[] positions = { 0 };
        display.syncExec(() -> {
            shell[0] = new Shell(display);
            shell[0].setLayout(new FillLayout(SWT.HORIZONTAL));
            shell[0].setBounds(30, 30, 900, 500);
            sourcePane(shell[0], "@Rule"); //$NON-NLS-1$
            sourcePane(shell[0], "@RegisterExtension"); //$NON-NLS-1$
            connector[0] = new Canvas(shell[0], SWT.NONE);
            connector[0].addPaintListener(event -> {
                event.gc.setBackground(display.getSystemColor(blue[0] ? SWT.COLOR_BLUE : SWT.COLOR_RED));
                event.gc.fillRectangle(connector[0].getClientArea());
                paintedBlue[0] |= blue[0];
            });
            shell[0].open();
            shell[0].layout(true, true);
            connector[0].setFocus();
            var bounds = connector[0].getClientArea();
            pixel[0] = display.map(connector[0], shell[0], new Point(bounds.width / 2, bounds.height / 2));
            expected[0] = display.getSystemColor(SWT.COLOR_BLUE).getRGB();
        });
        try {
            Path image = temporary.resolve("late-compare-paint.png"); //$NON-NLS-1$
            SWTWorkbenchBot bot = new SWTWorkbenchBot();
            PinnedFilePreviewDriver.capture(new SWTBotShell(shell[0]), bot, image, () -> {
                boolean positioned = PinnedFilePreviewDriver.showVisibleDiff(shell[0], "@Rule", "@RegisterExtension"); //$NON-NLS-1$ //$NON-NLS-2$
                if (positioned && ++positions[0] == 2) {
                    // Compare connectors can paint on a later UI turn without changing either source pane.
                    display.asyncExec(() -> {
                        blue[0] = true;
                        connector[0].redraw();
                    });
                }
                return positioned;
            });
            bot.waitUntil(new DefaultCondition() {
                @Override public boolean test() {
                    return UIThreadRunnable.syncExec(display, (Result<Boolean>) () -> paintedBlue[0]);
                }
                @Override public String getFailureMessage() {
                    return "The regression must execute the queued native connector repaint"; //$NON-NLS-1$
                }
            });
            ImageData captured = new ImageData(image.toString());
            assertEquals(expected[0], captured.palette.getRGB(captured.getPixel(pixel[0].x, pixel[0].y)),
                    "Stable source viewports do not prove that the native comparison has finished painting"); //$NON-NLS-1$
        } finally {
            display.syncExec(() -> shell[0].dispose());
        }
    }

    private static void sourcePane(Shell shell, String annotation) {
        StyledText pane = new StyledText(shell, SWT.BORDER | SWT.H_SCROLL | SWT.V_SCROLL);
        pane.setEditable(false);
        pane.setText("header\n".repeat(8) + annotation + "\n" + "following line\n".repeat(80)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
    }
}
