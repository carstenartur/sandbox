/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.jdt.ui.helper.views;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.jdt.internal.corext.fix.CleanUpConstants;
import org.eclipse.jdt.internal.ui.JavaPlugin;
import org.eclipse.jdt.internal.ui.preferences.cleanup.CleanUpTabPage;
import org.eclipse.jdt.internal.ui.preferences.formatter.IModifyDialogTabPage.IModificationListener;
import org.eclipse.jdt.ui.cleanup.CleanUpOptions;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;

/** Exercises the registered JUnit page without restarting the native workbench. */
final class JUnitCleanupTabSelectionContract {

	private static final IModificationListener NO_OP_LISTENER= new IModificationListener() {
		@Override
		public void updateStatus(IStatus status) {
		}

		@Override
		public void valuesModified() {
		}
	};

	private JUnitCleanupTabSelectionContract() {
	}

	static void verify() {
		FutureTask<Void> verification= new FutureTask<>(() -> {
			var registry= JavaPlugin.getDefault().getCleanUpRegistry();
			var descriptors= Arrays.stream(registry.getCleanUpTabPageDescriptors(CleanUpConstants.DEFAULT_CLEAN_UP_OPTIONS))
					.filter(descriptor -> "JUnit Migration (Sandbox)".equals(descriptor.getName())).toList(); //$NON-NLS-1$
			assertEquals(1, descriptors.size(), "The real JUnit cleanup page must be registered exactly once"); //$NON-NLS-1$
			CleanUpOptions defaults= registry.getDefaultOptions(CleanUpConstants.DEFAULT_CLEAN_UP_OPTIONS);
			// CleanUpTabPage uses identity-based HashSet iteration, as in the upstream regression.
			for (int iteration= 0; iteration < 50; iteration++) {
				Shell shell= new Shell();
				try {
					CleanUpTabPage page= descriptors.getFirst().createTabPage();
					assertEquals("org.sandbox.jdt.internal.ui.preferences.cleanup.HelpAwareSandboxCodeTabPage", //$NON-NLS-1$
							page.getClass().getName(), "The registry must create the production JUnit page"); //$NON-NLS-1$
					page.setOptionsKind(CleanUpConstants.DEFAULT_CLEAN_UP_OPTIONS);
					page.setModifyListener(NO_OP_LISTENER);
					Map<String, String> values= new HashMap<>();
					for (String key : defaults.getKeys()) {
						values.put(key, CleanUpOptions.FALSE);
					}
					page.setWorkingValues(values);
					List<Button> checkboxes= checkboxes(page.createContents(shell));
					assertFalse(checkboxes.isEmpty(), "The production page must contain real checkboxes"); //$NON-NLS-1$
					assertSelection(page, checkboxes, false, iteration, "initial"); //$NON-NLS-1$
					page.doSetAll(true);
					assertSelection(page, checkboxes, true, iteration, "select-all"); //$NON-NLS-1$
					if (iteration == 0) {
						// Cover the root-first order independently of HashSet iteration.
						Button root= checkboxes.stream().filter(button ->
								"Enable JUnit migrations and compatibility rewrites".equals(button.getText())) //$NON-NLS-1$
								.findFirst().orElseThrow();
						root.setSelection(false);
						Event event= new Event();
						event.widget= root;
						root.notifyListeners(SWT.Selection, event);
					}
					page.doSetAll(false);
					assertSelection(page, checkboxes, false, iteration, "deselect-all"); //$NON-NLS-1$
				} finally {
					try {
						// JavaPreview schedules updates asynchronously; its controls must remain alive.
						while (shell.getDisplay().readAndDispatch()) {
						}
					} finally {
						shell.dispose();
					}
				}
			}
		}, null);
		// Eclipse's event-loop handler can consume failures thrown by syncExec.
		// FutureTask captures them so the calling JUnit thread fails as well.
		Display.getDefault().syncExec(verification);
		try {
			verification.get();
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new AssertionError("Native JUnit page verification was interrupted", exception); //$NON-NLS-1$
		} catch (ExecutionException exception) {
			throw new AssertionError("Native JUnit page verification failed", exception.getCause()); //$NON-NLS-1$
		}
		System.out.println("[help-screenshots] JUNIT_TAB_SELECTION verified 50 fresh production pages"); //$NON-NLS-1$
	}

	private static void assertSelection(CleanUpTabPage page, List<Button> checkboxes, boolean selected,
			int iteration, String stage) {
		String context= "JUnit cleanup page " + iteration + " " + stage; //$NON-NLS-1$ //$NON-NLS-2$
		List<String> selectedLabels= checkboxes.stream().filter(Button::getSelection).map(Button::getText).toList();
		assertAll(context,
				() -> assertEquals(selected ? page.getCleanUpCount() : 0, page.getSelectedCleanUpCount(), context),
				() -> assertTrue(checkboxes.stream().allMatch(button -> button.getSelection() == selected),
						() -> context + ": selected checkboxes " + selectedLabels)); //$NON-NLS-1$
	}

	private static List<Button> checkboxes(Composite contents) {
		List<Button> result= new ArrayList<>();
		var pending= new ArrayDeque<Control>();
		pending.add(contents);
		while (!pending.isEmpty()) {
			Control control= pending.removeFirst();
			if (control instanceof Button button && (button.getStyle() & SWT.CHECK) != 0) {
				result.add(button);
			}
			if (control instanceof Composite composite) {
				pending.addAll(List.of(composite.getChildren()));
			}
		}
		return result;
	}
}
