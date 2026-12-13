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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.TabFolder;
import org.eclipse.swt.widgets.TabItem;
import org.junit.jupiter.api.Test;

/** Real SWT clipping and scroll-position tests; no screenshot baseline or SWTBot session is needed. */
@SuppressWarnings("nls")
class CodePatternsScreenshotVisibilityTest {

	@Test
	void uiDispatchPreservesFailuresEvenWhenWorkbenchHandlersConsumeThem() {
		for (Throwable expected : List.of(new AssertionError("Fixture assertion"),
				new IllegalStateException("Fixture exception"))) {
			AtomicReference<Throwable> actual= new AtomicReference<>();
			Display display= Display.getDefault();
			display.syncExec(() -> {
				Consumer<Error> errorHandler= display.getErrorHandler();
				Consumer<RuntimeException> exceptionHandler= display.getRuntimeExceptionHandler();
				try {
					display.setErrorHandler(error -> { });
					display.setRuntimeExceptionHandler(exception -> { });
					try {
						runOnDisplay(() -> {
							if (expected instanceof Error error) {
								throw error;
							}
							throw (RuntimeException) expected;
						});
					} catch (RuntimeException | Error failure) {
						actual.set(failure);
					}
				} finally {
					display.setErrorHandler(errorHandler);
					display.setRuntimeExceptionHandler(exceptionHandler);
				}
			});
			assertSame(expected, actual.get(), "UI fixture failures must reach JUnit unchanged");
		}
	}

	private static void runOnDisplay(Runnable action) {
		AtomicReference<Throwable> failure= new AtomicReference<>();
		Display.getDefault().syncExec(() -> {
			try {
				action.run();
			} catch (RuntimeException | Error thrown) {
				failure.set(thrown);
			}
		});
		// Workbench handlers can consume failures thrown inside syncExec, even on the UI thread.
		// Rethrow outside SWT dispatch so JUnit receives the original failure.
		if (failure.get() instanceof Error error) {
			throw error;
		}
		if (failure.get() instanceof RuntimeException exception) {
			throw exception;
		}
	}

	@Test
	void trailingEmptySpaceMayBeClippedButNotTheCheckboxLabel() {
		withCheckbox(button -> {
			assertFalse(CodePatternsScreenshotVisibility.controlProblem(button).isEmpty(),
					"Fixture must reproduce a control wider than the viewport");
			assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button));
		});
	}

	@Test
	void junitPolicyFitsWhenTheWindowCannotGrow() {
		runOnDisplay(() -> {
			Shell shell= new Shell(Display.getDefault());
			try {
				shell.setLayout(new FillLayout());
				SashForm split= new SashForm(shell, SWT.HORIZONTAL);
				ScrolledComposite viewport= new ScrolledComposite(split, SWT.V_SCROLL);
				Composite content= new Composite(viewport, SWT.NONE);
				Button button= new Button(content, SWT.CHECK | SWT.LEFT);
				button.setText("Best effort: migrate every proven construct and add @todo scaffolds for unresolved gaps (manual repair may be required)");
				Point preferred= button.computeSize(SWT.DEFAULT, SWT.DEFAULT);
				button.setBounds(10, 10, preferred.x, preferred.y);
				content.setSize(preferred.x + 20, preferred.y + 20);
				viewport.setContent(content);
				Composite preview= new Composite(split, SWT.NONE);
				split.setWeights(1, 1);

				Rectangle size= shell.computeTrim(0, 0, preferred.x * 3 / 2, 240);
				shell.setMaximumSize(size.width, size.height);
				shell.setSize(size.width, size.height);
				shell.open();
				shell.layout(true, true);
				int windowWidth= shell.getClientArea().width;
				int previewWidth= preview.getSize().x;
				assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Fixture must clip the caption");

				assertEquals("", FocusedCleanupConfigurationScreenshots.showCompleteJUnitPolicy(button));

				assertEquals(windowWidth, shell.getClientArea().width, "The host still limits the dialog");
				assertTrue(preview.getSize().x > 0 && preview.getSize().x < previewWidth,
						"The preview must give the complete caption room on a smaller display");
				assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button));
			} finally {
				shell.dispose();
			}
		});
	}

	@Test
	void eitherHorizontalLabelEdgeBeingClippedIsRejected() {
		withCheckbox(button -> {
			Point preferred= button.computeSize(SWT.DEFAULT, SWT.DEFAULT);
			Composite viewport= button.getParent().getParent();
			button.setLocation(viewport.getClientArea().width - preferred.x + 1, 10);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Right edge");
			button.setLocation(-1, 10);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Left indicator");
		});
	}

	@Test
	void verticalClippingIsRejectedUntilTheOptionIsScrolledIntoView() {
		withCheckbox(button -> {
			ScrolledComposite viewport= (ScrolledComposite) button.getParent().getParent();
			button.setLocation(10, viewport.getClientArea().height - button.getSize().y + 1);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Bottom edge");
			button.setLocation(10, 300);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Outside viewport");
			viewport.setOrigin(0, 290);
			assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button));
		});
	}

	@Test
	void undersizedHiddenAndDisposedOptionsAreRejected() {
		withCheckbox(button -> {
			Point original= button.getSize();
			Point preferred= button.computeSize(SWT.DEFAULT, SWT.DEFAULT);
			button.setSize(preferred.x - 1, original.y);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Narrow control");
			button.setSize(original.x, preferred.y - 1);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Short control");
			button.setSize(original);
			button.getParent().setVisible(false);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Hidden ancestor");
			button.dispose();
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Disposed control");
		});
	}

	@Test
	void clippingByAnOuterAncestorIsNotIgnored() {
		withCheckbox(button -> {
			Composite viewport= button.getParent().getParent();
			Shell shell= button.getShell();
			viewport.setLocation(shell.getClientArea().width - 15, 0);
			assertFalse(CodePatternsScreenshotVisibility.checkboxProblem(button).isEmpty(), "Clipped by shell");
		});
	}

	@Test
	void anOwnedDialogIsNotClippedToItsSmallerOwner() {
		withOwnedDialog((button, preview) -> {
			Shell dialog= button.getShell();
			Composite owner= dialog.getParent();
			Rectangle ownerArea= owner.getDisplay().map(owner, null, owner.getClientArea());
			for (var control : List.of(button, preview)) {
				Point size= control.getSize();
				Rectangle area= control.getDisplay().map(control, null, new Rectangle(0, 0, size.x, size.y));
				assertFalse(area.intersection(ownerArea).equals(area), "Fixture must exceed the owner window");
				assertEquals("", CodePatternsScreenshotVisibility.controlProblem(control));
			}
			assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button));
		});
	}

	@Test
	void anOwnedDialogsOwnClientAreaStillClipsItsControls() {
		withOwnedDialog((button, preview) -> {
			Rectangle client= button.getShell().getClientArea();
			button.setLocation(client.width - button.getSize().x + 1, 10);
			assertTrue(CodePatternsScreenshotVisibility.checkboxProblem(button).contains("Shell viewport"),
					"The dialog itself must reject a clipped checkbox");
			button.setLocation(10, 10);
			assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button));
			preview.setLocation(10, client.height - preview.getSize().y + 1);
			assertTrue(CodePatternsScreenshotVisibility.controlProblem(preview).contains("Shell viewport"),
					"The dialog itself must reject a clipped preview");
			preview.setLocation(10, 80);
			assertEquals("", CodePatternsScreenshotVisibility.controlProblem(preview));
		});
	}

	@Test
	void nativeTabFoldersKeepTheVisibleBottomOfTheirSelectedPage() {
		for (int position : new int[] { SWT.TOP, SWT.BOTTOM }) {
			withTabFolder(position, preview -> {
				assertEquals("", CodePatternsScreenshotVisibility.controlProblem(preview),
						"The selected page's visible bottom must not be clipped by the tab strip");
			});
		}
	}

	@Test
	void nativeTabFoldersStillRejectActuallyClippedPreviewControls() {
		for (int position : new int[] { SWT.TOP, SWT.BOTTOM }) {
			withTabFolder(position, preview -> {
				Rectangle page= preview.getParent().getClientArea();
				preview.setLocation(10, page.height - preview.getSize().y + 1);
				assertFalse(CodePatternsScreenshotVisibility.controlProblem(preview).isEmpty(), "Bottom edge");
				preview.setLocation(-1, 10);
				assertFalse(CodePatternsScreenshotVisibility.controlProblem(preview).isEmpty(), "Left edge");
				preview.setLocation(10, -1);
				assertFalse(CodePatternsScreenshotVisibility.controlProblem(preview).isEmpty(), "Top edge");
				preview.setLocation(page.width - preview.getSize().x + 1, 10);
				assertFalse(CodePatternsScreenshotVisibility.controlProblem(preview).isEmpty(), "Right edge");
				preview.setLocation(0, 0);
				assertEquals("", CodePatternsScreenshotVisibility.controlProblem(preview), "Top-left exact fit");
				preview.setLocation(page.width - preview.getSize().x, page.height - preview.getSize().y);
				assertEquals("", CodePatternsScreenshotVisibility.controlProblem(preview), "Bottom-right exact fit");
				preview.setLocation(10, page.height - preview.getSize().y - 10);
				assertEquals("", CodePatternsScreenshotVisibility.controlProblem(preview));
			});
		}
	}

	@Test
	void scrollingAGroupUsesItsOuterFrameRatherThanItsClientOrigin() {
		for (int sectionY : new int[] { 0, 300 }) {
			withGroup(sectionY, (button, viewport) -> {
				Composite section= button.getParent();
				Rectangle sectionBounds= section.getBounds();
				Rectangle optionBounds= button.getBounds();
				assertTrue(sectionBounds.height > viewport.getClientArea().height,
						"The whole section must not fit in the viewport");
				CodePatternsConfigurationScreenshot.scrollToOption(button);
				Point outerTop= section.getDisplay().map(section.getParent(), viewport, section.getLocation());
				assertTrue(viewport.getClientArea().contains(outerTop), "The native section title must start in view");
				assertEquals("", CodePatternsConfigurationScreenshot.optionSectionProblem(button));
				assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button));
				assertEquals(sectionBounds, section.getBounds(), "Scrolling must not resize or move the section");
				assertEquals(optionBounds, button.getBounds(), "Scrolling must not alter the option geometry");
			});
		}
	}

	@Test
	void aVisibleCheckboxDoesNotAuthorizeAClippedSectionStart() {
		withGroup(300, (button, viewport) -> {
			CodePatternsConfigurationScreenshot.scrollToOption(button);
			assertEquals("", CodePatternsConfigurationScreenshot.optionSectionProblem(button));
			viewport.setOrigin(0, button.getParent().getBounds().y + 1);
			assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button),
					"The checkbox alone must still pass, reproducing the missing heading guard");
			assertFalse(CodePatternsConfigurationScreenshot.optionSectionProblem(button).isEmpty(),
					"A later scroll must invalidate readiness even when the option remains visible");
			CodePatternsConfigurationScreenshot.scrollToOption(button);
			assertEquals("", CodePatternsConfigurationScreenshot.optionSectionProblem(button));
			assertEquals("", CodePatternsScreenshotVisibility.checkboxProblem(button));
		});
	}

	@Test
	void smallerPreviewKeepsTheLeadingShiftExampleAndAfterCodeVisible() {
		withPreview(preview -> {
			String original= preview.getText();
			Point selection= preview.getSelection();
			int first= original.indexOf("int mask = 1 << 32;");
			int firstLine= preview.getLineAtOffset(first);
			assertTrue(firstLine > 0, "Other cleanup previews precede the documented shift example");
			for (int lines : new int[] { 37, 36, 37 }) {
				Rectangle trim= preview.computeTrim(0, 0, 900, lines * preview.getLineHeight());
				preview.setSize(trim.width, trim.height);
				CodePatternsConfigurationScreenshot.positionPreview(preview);
				assertEquals(firstLine, preview.getTopIndex(), "Anchor must survive the smaller Eclipse footer viewport");
				assertEquals("", CodePatternsConfigurationScreenshot.previewProblem(preview));
				assertEquals(original, preview.getText(), "Framing must preserve the live preview document");
				assertEquals(selection, preview.getSelection(), "Framing must not move the caret or select text");
			}
		});
	}

	@Test
	void afterCodeAloneDoesNotAuthorizeAHiddenLeadingShiftExample() {
		withPreview(preview -> {
			int first= preview.getText().indexOf("int mask = 1 << 32;");
			int line= preview.getLineAtOffset(first);
			preview.setTopIndex(line + 1);
			assertFalse(CodePatternsConfigurationScreenshot.previewProblem(preview).isEmpty(),
					"A complete hidden first line must invalidate the capture");
			preview.setTopPixel(line * preview.getLineHeight() + 1);
			assertFalse(CodePatternsConfigurationScreenshot.previewProblem(preview).isEmpty(),
					"Even a partially clipped first line must invalidate the capture");
			preview.setText(preview.getText().replace("int mask = 1 << 32;", "int missing = 1;"));
			assertTrue(CodePatternsConfigurationScreenshot.previewProblem(preview).contains("Missing preview statement"),
					"After code must not conceal a missing leading example in the live document");
		});
	}

	@Test
	void showingTheLeadingExampleStillRequiresTheAfterStatements() {
		withPreview(preview -> {
			Rectangle trim= preview.computeTrim(0, 0, 900, 10 * preview.getLineHeight());
			preview.setSize(trim.width, trim.height);
			CodePatternsConfigurationScreenshot.positionPreview(preview);
			assertTrue(CodePatternsConfigurationScreenshot.previewProblem(preview)
					.contains("// After applying .sandbox-hint rules:"),
					"A viewport that clips the after statements must remain a failure");
		});
	}

	private static void withPreview(Consumer<StyledText> assertion) {
		runOnDisplay(() -> {
			Shell shell= new Shell(Display.getDefault());
			try {
				StyledText preview= new StyledText(shell, SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL);
				// The production page concatenates earlier cleanup previews, then the shift
				// example and later hint-file output. Trailing blank lines affect SWT's clamp.
				preview.setText("// Earlier cleanup preview\n".repeat(8)
						+ "int mask = 1 << 32;  // BUG: equivalent to 1 << 0\n"
						+ "long flag = 1L << 32; // OK for long\n"
						+ "// Further cleanup preview\n".repeat(30)
						+ "// After applying .sandbox-hint rules:\n"
						+ "String s = String.valueOf(value);\n"
						+ "boolean empty = list.isEmpty();\n\n");
				Rectangle trim= preview.computeTrim(0, 0, 900, 36 * preview.getLineHeight());
				preview.setBounds(10, 10, trim.width, trim.height);
				shell.setSize(trim.width + 40, trim.height + 70);
				shell.open();
				assertion.accept(preview);
			} finally {
				shell.dispose();
			}
		});
	}

	private static void withGroup(int sectionY, BiConsumer<Button, ScrolledComposite> assertion) {
		runOnDisplay(() -> {
			Shell shell= new Shell(Display.getDefault());
			try {
				ScrolledComposite viewport= new ScrolledComposite(shell, SWT.H_SCROLL | SWT.V_SCROLL);
				Composite content= new Composite(viewport, SWT.NONE);
				Group section= new Group(content, SWT.NONE);
				section.setText("Declarative transformations (.sandbox-hint files)");
				Button button= new Button(section, SWT.CHECK | SWT.LEFT);
				button.setText("Apply transformation rules from .sandbox-hint files");
				Point preferred= button.computeSize(SWT.DEFAULT, SWT.DEFAULT);
				int width= preferred.x + 100;
				shell.setSize(width + 100, 400);
				viewport.setBounds(10, 10, width, 200);
				content.setSize(width + 600, 1200);
				viewport.setContent(content);
				section.setBounds(10, sectionY, width + 550, 700);
				button.setBounds(10, 15, width + 500, preferred.y);
				shell.open();
				assertion.accept(button, viewport);
			} finally {
				shell.dispose();
			}
		});
	}

	private static void withTabFolder(int position, Consumer<StyledText> assertion) {
		runOnDisplay(() -> {
			Shell shell= new Shell(Display.getDefault());
			try {
				shell.setSize(700, 500);
				TabFolder folder= new TabFolder(shell, position);
				TabItem item= new TabItem(folder, SWT.NONE);
				item.setText("Code Patterns");
				Composite page= new Composite(folder, SWT.NONE);
				item.setControl(page);
				StyledText preview= new StyledText(page, SWT.BORDER);
				preview.setText("boolean empty = list.isEmpty();");
				// Resize after attaching the selected page: GTK initially allocates it at 1x1.
				// shell.layout() cannot resize the page when the shell has no Layout.
				folder.setBounds(10, 10, 600, 400);
				shell.open();
				shell.layout(true, true);
				Rectangle client= page.getClientArea();
				assertTrue(client.width > 100 && client.height > 100, "The native tab page must be allocated");
				preview.setBounds(10, client.height - 70, client.width - 20, 60);
				assertion.accept(preview);
			} finally {
				shell.dispose();
			}
		});
	}

	private static void withOwnedDialog(BiConsumer<Button, StyledText> assertion) {
		runOnDisplay(() -> {
			Shell owner= new Shell(Display.getDefault());
			try {
				owner.setSize(80, 80);
				owner.open();
				Shell dialog= new Shell(owner, SWT.DIALOG_TRIM | SWT.APPLICATION_MODAL);
				Button button= new Button(dialog, SWT.CHECK | SWT.LEFT);
				button.setText("Apply transformation rules from .sandbox-hint files");
				Point preferred= button.computeSize(SWT.DEFAULT, SWT.DEFAULT);
				dialog.setSize(preferred.x + 200, 300);
				button.setBounds(10, 10, preferred.x, preferred.y);
				StyledText preview= new StyledText(dialog, SWT.BORDER);
				preview.setText("boolean empty = list.isEmpty();");
				preview.setBounds(10, 80, preferred.x, 60);
				dialog.open();
				assertion.accept(button, preview);
			} finally {
				// Disposing the owner also disposes its owned dialog, including assertion failures.
				owner.dispose();
			}
		});
	}

	private static void withCheckbox(Consumer<Button> assertion) {
		runOnDisplay(() -> {
			Shell shell= new Shell(Display.getDefault());
			try {
				ScrolledComposite viewport= new ScrolledComposite(shell, SWT.H_SCROLL | SWT.V_SCROLL);
				Composite content= new Composite(viewport, SWT.NONE);
				Button button= new Button(content, SWT.CHECK | SWT.LEFT);
				button.setText("Apply transformation rules from .sandbox-hint files");
				Point preferred= button.computeSize(SWT.DEFAULT, SWT.DEFAULT);
				int width= preferred.x + 100;
				shell.setSize(width + 100, 400);
				viewport.setBounds(10, 10, width, 200);
				content.setSize(width + 600, 1000);
				viewport.setContent(content);
				button.setBounds(10, 10, width + 500, preferred.y);
				shell.open();
				assertion.accept(button);
			} finally {
				shell.dispose();
			}
		});
	}
}
