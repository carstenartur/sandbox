/*
 * Copyright (c) 2026 Carsten Hammer.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.ui.migration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CLabel;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.eclipse.ui.part.ViewPart;

import org.sandbox.jdt.internal.ui.migration.MigrationReport.Batch;

/** Read-only inspection of a CHECK report. Selecting a file still selects its entire batch. */
public final class JUnitMigrationBatchesView extends ViewPart {
	private Button open;
	private CLabel summary;
	private Tree batches;
	private CTabFolder details;
	private CTabItem dependencies;
	private CTabItem prerequisites;
	private CTabItem diagnostics;
	private Text arguments;
	private Button copy;
	private MigrationReport report;

	@Override
	public void createPartControl(Composite parent) {
		parent.setLayout(new GridLayout(2, false));
		open= new Button(parent, SWT.PUSH);
		open.setText(Messages.open);
		open.addListener(SWT.Selection, event -> chooseReport());
		summary= new CLabel(parent, SWT.NONE);
		summary.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		summary.setText(Messages.hint);

		SashForm panes= new SashForm(parent, SWT.HORIZONTAL);
		panes.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1));
		batches= new Tree(panes, SWT.BORDER | SWT.SINGLE | SWT.H_SCROLL | SWT.V_SCROLL);
		batches.addListener(SWT.Selection, event -> selectBatch());
		details= new CTabFolder(panes, SWT.BORDER);
		dependencies= tab(Messages.dependencies);
		prerequisites= tab(Messages.prerequisites);
		diagnostics= tab(Messages.diagnostics);
		details.setSelection(dependencies);
		panes.setWeights(new int[] { 42, 58 });

		copy= new Button(parent, SWT.PUSH);
		copy.setText(Messages.copy);
		copy.setToolTipText(Messages.copyHint);
		copy.setEnabled(false);
		arguments= new Text(parent, SWT.BORDER | SWT.SINGLE | SWT.READ_ONLY);
		arguments.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		arguments.setToolTipText(Messages.copyHint);
		copy.addListener(SWT.Selection, event -> {
			arguments.setFocus();
			arguments.selectAll();
			arguments.copy();
		});
	}

	private CTabItem tab(String title) {
		CTabItem item= new CTabItem(details, SWT.NONE);
		item.setText(title);
		item.setControl(new Text(details, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL));
		return item;
	}

	private static void show(CTabItem tab, String title, List<String> rows) {
		tab.setText(title + " (" + rows.size() + ")"); //$NON-NLS-1$ //$NON-NLS-2$
		((Text) tab.getControl()).setText(rows.isEmpty() ? Messages.none : String.join(System.lineSeparator(), rows));
	}

	private void chooseReport() {
		FileDialog dialog= new FileDialog(open.getShell(), SWT.OPEN);
		dialog.setText(Messages.choose);
		dialog.setFilterExtensions(new String[] { "*.json", "*" }); //$NON-NLS-1$ //$NON-NLS-2$
		dialog.openDialog().ifPresent(this::load);
	}

	private void load(String path) {
		open.setEnabled(false);
		summary.setText(Messages.loading);
		summary.setToolTipText(path);
		batches.removeAll();
		report= null;
		selectBatch();
		show(diagnostics, Messages.diagnostics, List.of());
		var display= open.getDisplay();
		Job job= Job.create(Messages.loading, monitor -> {
			Runnable update;
			try {
				MigrationReport loaded= MigrationReport.read(Path.of(path));
				update= () -> displayReport(loaded);
			} catch (IOException | RuntimeException failure) {
				update= () -> {
					summary.setText(Messages.error);
					MessageDialog.openError(open.getShell(), Messages.error, path + "\n" + failure.getMessage()); //$NON-NLS-1$
					open.setFocus();
				};
			}
			if (!display.isDisposed()) {
				Runnable finish= update;
				display.asyncExec(() -> {
					if (!open.isDisposed()) {
						open.setEnabled(true);
						finish.run();
					}
				});
			}
		});
		job.setSystem(true);
		job.schedule();
	}

	private void displayReport(MigrationReport loaded) {
		report= loaded;
		show(diagnostics, Messages.diagnostics, report.diagnostics());
		if (report.batches().isEmpty()) {
			summary.setText(NLS.bind(Messages.empty, report.project()));
			details.setSelection(diagnostics);
			details.setFocus();
			return;
		}
		summary.setText(NLS.bind(Messages.summary,
				new Object[] { report.project(), report.batches().size(), report.batchMaxFiles() }));
		batches.setRedraw(false);
		try {
			int index= 0;
			for (Batch batch : report.batches()) {
				TreeItem item= new TreeItem(batches, SWT.NONE);
				item.setData(batch);
				String tag= batch.oversized() ? Messages.oversized : ""; //$NON-NLS-1$
				item.setText(NLS.bind(Messages.batch, new Object[] { ++index, batch.files().size(), tag }));
				for (String file : batch.files()) {
					new TreeItem(item, SWT.NONE).setText(file);
				}
			}
			TreeItem first= batches.getItem(0);
			first.setExpanded(true);
			batches.setSelection(first);
		} finally {
			batches.setRedraw(true);
		}
		details.setSelection(dependencies);
		selectBatch();
		batches.setFocus();
	}

	private void selectBatch() {
		TreeItem[] selection= batches.getSelection();
		Batch batch= null;
		if (selection.length > 0) {
			TreeItem item= selection[0];
			batch= (Batch) (item.getParentItem() == null ? item : item.getParentItem()).getData();
		}
		show(dependencies, Messages.dependencies, batch == null ? List.of() : batch.dependencies());
		show(prerequisites, Messages.prerequisites, batch == null ? List.of() : batch.prerequisites());
		arguments.setText(batch == null ? "" : report.applyArguments(batch)); //$NON-NLS-1$
		copy.setEnabled(batch != null);
	}

	@Override
	public void setFocus() {
		if (open != null && !open.isDisposed()) {
			(batches.getItemCount() == 0 ? open : batches).setFocus();
		}
	}

	private static final class Messages extends NLS {
		public static String open, choose, hint, loading, error, summary, empty, batch, oversized;
		public static String dependencies, prerequisites, diagnostics, none, copy, copyHint;

		static {
			initializeMessages("org.sandbox.jdt.internal.ui.migration.messages", Messages.class); //$NON-NLS-1$
		}
	}
}
