/* SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.oomph.probe;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.bouncycastle.openpgp.PGPPublicKey;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.debug.core.DebugPlugin;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.equinox.app.IApplication;
import org.eclipse.equinox.app.IApplicationContext;
import org.eclipse.equinox.internal.p2.director.app.DirectorApplication.AvoidTrustPromptService;
import org.eclipse.equinox.p2.core.UIServices;
import org.eclipse.equinox.p2.metadata.IArtifactKey;
import org.eclipse.equinox.p2.metadata.ILicense;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.launching.JavaRuntime;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.m2e.core.MavenPlugin;
import org.eclipse.oomph.internal.setup.SetupPrompter;
import org.eclipse.oomph.internal.ui.EarlyStart;
import org.eclipse.oomph.base.BasePackage;
import org.eclipse.oomph.p2.core.P2Util;
import org.eclipse.oomph.setup.Configuration;
import org.eclipse.oomph.setup.Index;
import org.eclipse.oomph.setup.ProductVersion;
import org.eclipse.oomph.setup.Project;
import org.eclipse.oomph.setup.ProjectCatalog;
import org.eclipse.oomph.setup.SetupPackage;
import org.eclipse.oomph.setup.SetupFactory;
import org.eclipse.oomph.setup.SetupTask;
import org.eclipse.oomph.setup.SetupTaskContext;
import org.eclipse.oomph.setup.Trigger;
import org.eclipse.oomph.setup.VariableTask;
import org.eclipse.oomph.setup.git.GitCloneTask;
import org.eclipse.oomph.setup.impl.CompoundTaskImpl;
import org.eclipse.oomph.setup.ui.wizards.SetupWizard;
import org.eclipse.oomph.setup.ui.wizards.SetupWizardDialog;
import org.eclipse.oomph.setup.ui.wizards.ProjectPage;
import org.eclipse.oomph.setup.internal.core.SetupContext;
import org.eclipse.oomph.setup.internal.core.SetupTaskPerformer;
import org.eclipse.oomph.setup.internal.core.util.SetupCoreUtil;
import org.eclipse.oomph.setup.internal.core.util.ResourceMirror;
import org.eclipse.oomph.setup.log.ProgressLog;
import org.eclipse.oomph.setup.p2.SetupP2Package;
import org.eclipse.oomph.ui.UICallback;
import org.eclipse.oomph.ui.UIUtil;
import org.eclipse.oomph.util.OS;
import org.eclipse.oomph.util.Confirmer;
import org.eclipse.oomph.util.UserCallback;
import org.eclipse.pde.core.target.ITargetPlatformService;
import org.eclipse.pde.internal.core.PluginModelManager;
import org.eclipse.pde.internal.launching.launcher.BundleLauncherHelper;
import org.eclipse.pde.internal.launching.launcher.LaunchValidationOperation;
import org.eclipse.jface.wizard.IWizardPage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.IStartup;
import org.eclipse.ui.application.WorkbenchAdvisor;
import org.eclipse.ui.internal.Workbench;
import org.osgi.framework.FrameworkUtil;

/** Executed in a real SDK with Oomph, m2e, PDE and a running workbench. */
public class SetupProbe implements IApplication {
    private static final String ENTRY = "https://raw.githubusercontent.com/carstenartur/sandbox/main/"
            + "sandbox_oomph/sandboxproject.setup";
    private static final String PUBLIC_CATALOG =
            "https://raw.githubusercontent.com/eclipse-oomph/oomph/master/setups/com.github.projects.setup";
    private static final Set<String> ESSENTIAL_TASKS =
            Set.of("git.clone.sandbox", "sandbox.target", "sandbox.maven", "sandbox.projects");
    private volatile Throwable failure;
    private volatile String activeSetupTask = "workbench startup";
    private static volatile boolean deferredStartupCompleted;

    /** Invoked by Oomph's actual deferred startup job in the native SDK. */
    public static class DeferredStartupProbe implements IStartup {
        @Override
        public void earlyStartup() {
            Display.getDefault().syncExec(() -> {
                require(PlatformUI.isWorkbenchRunning(), "Deferred startup requires a running workbench");
                require(org.eclipse.core.runtime.Platform.getExtensionRegistry() != null,
                        "Deferred startup must finish before registry shutdown");
                deferredStartupCompleted = true;
            });
        }
    }

    @Override
    public Object start(IApplicationContext applicationContext) {
        Display display = PlatformUI.createDisplay();
        // Eclipse PDE 4.41 computes many classpaths in parallel after the
        // target-platform switch. A non-in-use OSGi wiring can yield null
        // from getRequiredWires(namespace), causing a PDE Classpath Update
        // NullPointerException before the workspace jobs have settled.
        // Use PDE's supported preference in this disposable acceptance
        // workspace; production user settings remain untouched.
        var pdePreferences = org.eclipse.pde.internal.core.PDECore.getDefault().getPreferencesManager();
        pdePreferences.setValue(
                org.eclipse.pde.internal.core.ICoreConstants.UPDATE_CLASSPATH_IN_PARALLEL, false);
        pdePreferences.savePluginPreferences();
        require(!pdePreferences.getBoolean(
                org.eclipse.pde.internal.core.ICoreConstants.UPDATE_CLASSPATH_IN_PARALLEL),
                "Acceptance runtime must update PDE classpaths sequentially");
        System.out.println("OOMPH_PDE_CLASSPATH_SEQUENTIAL_FOR_ACCEPTANCE");
        org.eclipse.core.runtime.ILogListener indexDiagnostic = this::captureIndexFailure;
        org.eclipse.core.runtime.Platform.addLogListener(indexDiagnostic);
        try {
            PlatformUI.createAndRunWorkbench(display, new WorkbenchAdvisor() {
                @Override
                public String getInitialWindowPerspectiveId() {
                    return "org.eclipse.jdt.ui.JavaPerspective";
                }

                @Override
                public void postStartup() {
                    // Workbench schedules its startup extensions after postStartup returns.
                    // Queue the verifier afterwards so joining that family cannot miss them.
                    display.asyncExec(() -> new Job("Verify Sandbox Oomph setup") {
                        @Override
                        protected IStatus run(org.eclipse.core.runtime.IProgressMonitor monitor) {
                            try {
                                awaitDeferredStartup(monitor);
                                require(deferredStartupCompleted,
                                        "Oomph deferred startup must complete before setup verification");
                                verify();
                            } catch (Throwable t) {
                                failure = t;
                                t.printStackTrace();
                            } finally {
                                display.asyncExec(() -> PlatformUI.getWorkbench().close());
                            }
                            return Status.OK_STATUS;
                        }
                    }.schedule());
                }
            });
        } finally {
            org.eclipse.core.runtime.Platform.removeLogListener(indexDiagnostic);
            display.dispose();
        }
        return failure == null ? EXIT_OK : Integer.valueOf(1);
    }

    private static void awaitDeferredStartup(org.eclipse.core.runtime.IProgressMonitor monitor)
            throws InterruptedException {
        var jobs = Job.getJobManager();
        jobs.join(Workbench.EARLY_STARTUP_FAMILY, monitor);
        // Oomph schedules a separate delayed job with no family. Join it while
        // the UI event loop is alive; its extensions may call Display.syncExec.
        for (Job job : jobs.find(null)) {
            if (job.getClass().getEnclosingClass() == EarlyStart.class) {
                job.join();
            }
        }
    }


    private void captureIndexFailure(IStatus status, String plugin) {
        if (!JavaCore.PLUGIN_ID.equals(status.getPlugin()) || !status.matches(IStatus.ERROR)
                || !(status.getException() instanceof org.eclipse.jdt.core.JavaModelException exception)) {
            return;
        }
        // Observe the original failure only. Do not open/reconcile Java elements,
        // create links, refresh resources, or change the order of setup tasks.
        var modelStatus = exception.getJavaModelStatus();
        System.err.println("INDEX_ROOT_STATE task=" + activeSetupTask + " thread="
                + Thread.currentThread().getName() + " code=" + modelStatus.getCode());
        System.err.println("INDEX_ROOT_STATUS_PATH " + modelStatus.getPath());
        var elements = modelStatus.getElements();
        for (var element : elements == null ? new IJavaElement[0] : elements) {
            var path = element.getPath();
            System.err.println("INDEX_ROOT_ELEMENT type=" + element.getClass().getName()
                    + " handle=" + element.getHandleIdentifier() + " path=" + path);
            if (path != null) {
                var local = path.toFile().toPath();
                System.err.println("INDEX_ROOT_FILE exists=" + Files.exists(local)
                        + " directory=" + Files.isDirectory(local) + " readable=" + Files.isReadable(local));
                var links = ResourcesPlugin.getWorkspace().getRoot().findContainersForLocationURI(local.toUri());
                System.err.println("INDEX_ROOT_LINKS count=" + links.length);
                for (var link : links) {
                    System.err.println("INDEX_ROOT_LINK path=" + link.getFullPath() + " exists=" + link.exists()
                            + " linked=" + link.isLinked() + " projectOpen=" + link.getProject().isOpen()
                            + " location=" + link.getLocationURI());
                }
            }
        }
        var external = ResourcesPlugin.getWorkspace().getRoot().getProject(".org.eclipse.jdt.core.external.folders");
        System.err.println("INDEX_ROOT_EXTERNAL_PROJECT exists=" + external.exists() + " open=" + external.isOpen());
        var jna = org.eclipse.core.runtime.Platform.getBundle("com.sun.jna");
        System.err.println("INDEX_ROOT_BUNDLE " + (jna == null ? "unavailable" : jna.getLocation()
                + " classpath=" + jna.getHeaders("").get("Bundle-ClassPath")));
    }

    /**
     * Reproduce the public catalog's earliest model-loading step with the real
     * Oomph/EMF loader but without pre-registering Maven, Git, JDT, PDE,
     * predicates, project-import or working-set extension packages. A normal
     * full-SDK verification cannot expose missing xsi:schemaLocation mappings,
     * because its extension packages are already registered by the IDE.
     */
    private static void verifyColdCatalogLoad(Path root) throws Exception {
        verifyBrokenCatalogFails(root);
        ResourceSet isolated = createCoreOnlyResourceSet();
        EPackageRegistryImpl coreOnly = (EPackageRegistryImpl) isolated.getPackageRegistry();
        // This registry does NOT delegate to the running IDE's global registry.
        URI entry = URI.createURI(ENTRY);
        isolated.getURIConverter().getURIMap().put(entry,
                URI.createFileURI(root.resolve("sandbox_oomph/sandboxproject.setup").toString()));

        for (String extension : List.of("git", "maven", "jdt", "pde", "projects", "workingsets")) {
            String suffix = "workingsets".equals(extension) ? "workingsets" : extension;
            String namespace = "http://www.eclipse.org/oomph/setup/" + suffix + "/1.0";
            require(coreOnly.getEPackage(namespace) == null,
                    "Cold model registry is already provisioned: " + namespace);
        }
        require(coreOnly.getEPackage("http://www.eclipse.org/oomph/predicates/1.0") == null,
                "Cold model registry is already provisioned with predicates");

        Resource loaded = isolated.getResource(entry, true);
        require(loaded.getErrors().isEmpty(), "Cold public Oomph catalog load errors: " + loaded.getErrors());
        require(loaded.getContents().size() == 1 && loaded.getContents().get(0) instanceof Project,
                "Cold catalog did not load the public Sandbox Project");
        Project project = (Project)loaded.getContents().get(0);
        require("sandbox".equals(project.getName()) && project.getStreams().stream()
                .anyMatch(stream -> "main".equals(stream.getName())), "Cold catalog lost its public identity");

        Set<String> expected = ESSENTIAL_TASKS;
        Set<String> present = new TreeSet<>();
        var objects = EcoreUtil.getAllContents(loaded, false);
        while (objects.hasNext()) {
            if (!(objects.next() instanceof EObject object)) {
                continue;
            }
            // The EMF structural feature is named iD; only its XML serialization is "id".
            var idFeature = object.eClass().getEStructuralFeature("iD");
            if (idFeature != null && object.eGet(idFeature) instanceof String id && expected.contains(id)) {
                present.add(id);
            }
        }
        require(present.containsAll(expected),
                "Cold catalog lost extension task types. Present=" + present + ", expected=" + expected);
        System.out.println("COLD_OOMPH_CATALOG_VERIFIED: extension tasks " + present
                + " resolved through the public setup model");
    }


    /**
     * Exercise the same ResourceMirror and ProxyResolver used by
     * SetupWizard.IndexLoader. Nothing maps the public Github catalog or
     * Sandbox project URI onto a local test file: both must resolve online.
     * An unrelated broken Github project must not invalidate Sandbox.
     */
    private static void verifyPublicCatalogMirror() {
        ResourceSet resourceSet = SetupCoreUtil.createResourceSet();
        URI publicCatalogURI = URI.createURI(PUBLIC_CATALOG);
        URI sandboxURI = URI.createURI(ENTRY);
        // Oomph may pre-populate links to its published setups.zip archive.
        // Force this test to exercise the live public URLs, not the archive or
        // the candidate's local source tree. Check effective URI normalization.
        var uriConverter = resourceSet.getURIConverter();
        uriConverter.getURIMap().remove(publicCatalogURI);
        uriConverter.getURIMap().remove(sandboxURI);
        require(publicCatalogURI.equals(uriConverter.normalize(publicCatalogURI)),
                "Official Github catalog is still redirected: " + uriConverter.normalize(publicCatalogURI));
        require(sandboxURI.equals(uriConverter.normalize(sandboxURI)),
                "Public Sandbox project is still redirected: " + uriConverter.normalize(sandboxURI));

        ResourceMirror.WithProductImages mirror = new ResourceMirror.WithProductImages(resourceSet, 4) {
            @Override
            protected void run(String taskName, org.eclipse.core.runtime.IProgressMonitor monitor) {
                perform(List.of(publicCatalogURI));
                resolveProxies();
            }
        };
        mirror.begin(new NullProgressMonitor());
        Resource catalogResource = resourceSet.getResource(publicCatalogURI, false);
        require(catalogResource != null && catalogResource.isLoaded() && catalogResource.getErrors().isEmpty(),
                "Official Github catalog did not load: " + (catalogResource == null ? "missing" : catalogResource.getErrors()));
        require(catalogResource.getContents().size() == 1
                && catalogResource.getContents().get(0) instanceof ProjectCatalog,
                "Official Github catalog is not an Oomph ProjectCatalog");
        ProjectCatalog catalog = (ProjectCatalog) catalogResource.getContents().get(0);
        require("com.github".equals(catalog.getName()), "Wrong Github catalog: " + catalog.getName());

        // Resolve the actual entry from the official catalog, never a
        // synthetic catalog or an unverified local project file.
        Project sandbox = null;
        for (Project candidate : catalog.getProjects()) {
            if (ENTRY.equals(EcoreUtil.getURI(candidate).trimFragment().toString())) {
                sandbox = candidate;
                break;
            }
        }
        require(sandbox != null, "Sandbox is no longer listed in the official Github catalog");
        require(!sandbox.eIsProxy(), "Sandbox remains an unresolved catalog proxy");
        require("sandbox".equals(sandbox.getName()), "Unexpected Sandbox project identity");
        require(sandbox.getStreams().stream().anyMatch(stream -> "main".equals(stream.getName())),
                "Public Sandbox project has no Main stream");
        Resource sandboxResource = sandbox.eResource();
        require(sandboxResource != null && sandboxResource.isLoaded() && sandboxResource.getErrors().isEmpty(),
                "Public Sandbox resource has load errors: " + (sandboxResource == null ? "missing" : sandboxResource.getErrors()));

        Set<String> present = setupTaskIDs(sandboxResource);
        require(present.containsAll(ESSENTIAL_TASKS),
                "Public catalog discarded Sandbox extension tasks: " + present);
        System.out.println("OOMPH_PUBLIC_CATALOG_MIRROR_VERIFIED: " + PUBLIC_CATALOG
                + " -> " + ENTRY + " essentialTasks=" + present);
    }


    /**
     * Render the real Oomph ProjectPage in the disposable SWT workbench.
     * This is the exact page implementation shared by the Eclipse Installer
     * and the Oomph project importer, not a cloned or mocked tree:
     * SetupWizard.loadIndex(), ResourceMirror, CatalogManager and the
     * ProjectPage JFace content provider all run. The stand-alone Installer
     * product itself has a different release cadence and is not loaded here.
     *
     * Use a nonblocking WizardDialog so that the real SWT event loop keeps
     * processing index downloads and lazy tree expansion. Never click Finish
     * or install a second workspace.
     */
    private static void verifyProjectPageTree(Path run) throws Exception {
        Display display = PlatformUI.getWorkbench().getDisplay();
        CompletableFuture<String> verified = new CompletableFuture<>();
        AtomicReference<SetupWizardDialog> dialogRef = new AtomicReference<>();
        AtomicReference<String> state = new AtomicReference<>("project importer not opened");
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);

        display.asyncExec(() -> {
            try {
                Shell owner = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell();
                SetupWizard.Importer importer = new SetupWizard.Importer();
                SetupWizardDialog dialog = new SetupWizardDialog(owner, importer);
                dialog.setBlockOnOpen(false);
                dialog.open();
                dialogRef.set(dialog);
                display.timerExec(250, new Runnable() {
                    private boolean projectPageShown;
                    private boolean sandboxSelected;

                    @Override
                    public void run() {
                        if (verified.isDone()) {
                            return;
                        }
                        try {
                            if (System.nanoTime() > deadline) {
                                verified.completeExceptionally(new AssertionError(
                                        "Oomph ProjectPage UI timed out: " + state.get()));
                                return;
                            }
                            if (dialog.getShell() == null || dialog.getShell().isDisposed()) {
                                verified.completeExceptionally(new AssertionError("Project importer closed before catalog verification"));
                                return;
                            }

                            if (importer.getCatalogManager().getIndex() == null) {
                                state.set("waiting for official Oomph index");
                            } else {
                                IWizardPage page = importer.getPage("ProjectPage");
                                require(page instanceof ProjectPage, "Real Oomph ProjectPage is missing");
                                if (!projectPageShown) {
                                    // This is the same ProjectPage used in the Installer,
                                    // with its JFace content provider and selected catalog model.
                                    dialog.showPage(page);
                                    projectPageShown = true;
                                }
                                Tree tree = findCatalogTree(page.getControl());
                                if (tree == null || tree.isDisposed()) {
                                    state.set("waiting for ProjectPage tree");
                                } else {
                                    TreeItem github = findItem(tree.getItems(), "Github Projects");
                                    if (github == null) {
                                        state.set("Github Projects not visible; roots=" + labels(tree.getItems()));
                                    } else {
                                        expandItem(tree, github);
                                        TreeItem sandbox = findItem(github.getItems(), "Sandbox Project");
                                        if (sandbox == null) {
                                            state.set("Sandbox Project missing; catalog children=" + labels(github.getItems()));
                                        } else {
                                            // The Oomph ProjectPage tree lists projects,
                                            // not streams. It shows the selected stream in
                                            // the *separate table* after adding a project.
                                            Resource publicProject = importer.getResourceSet()
                                                    .getResource(URI.createURI(ENTRY), false);
                                            require(publicProject != null && publicProject.isLoaded()
                                                    && publicProject.getErrors().isEmpty(),
                                                    "Oomph ProjectPage has load errors: "
                                                    + (publicProject == null ? "missing" : publicProject.getErrors()));
                                            require(setupTaskIDs(publicProject).containsAll(ESSENTIAL_TASKS),
                                                    "ProjectPage lost Sandbox extension tasks");
                                            Table streamTable = findStreamTable(page.getControl());
                                            if (streamTable == null || streamTable.isDisposed()) {
                                                state.set("ProjectPage stream table is missing");
                                            } else if (containsSandboxMain(streamTable)) {
                                                captureProjectPageScreenshot(dialog.getShell(),
                                                        run.resolve("oomph-project-catalog.png"));
                                                verified.complete("Github Projects / Sandbox Project; stream table: Main");
                                            } else if (!sandboxSelected) {
                                                tree.setSelection(sandbox);
                                                Event selection = new Event();
                                                selection.item = sandbox;
                                                tree.notifyListeners(SWT.Selection, selection);
                                                ToolItem add = findProjectAction(page.getControl(), "choose");
                                                if (add == null) {
                                                    state.set("ProjectPage Add button not found");
                                                } else if (!add.isEnabled()) {
                                                    state.set("Sandbox selection did not enable Add");
                                                } else {
                                                    Event click = new Event();
                                                    click.item = add;
                                                    add.notifyListeners(SWT.Selection, click);
                                                    sandboxSelected = true;
                                                    state.set("waiting for selected Main stream table entry");
                                                }
                                            } else {
                                                state.set("Main not visible in stream table: " + tableContents(streamTable));
                                            }
                                        }
                                    }
                                }
                            }
                        } catch (Throwable t) {
                            verified.completeExceptionally(t);
                        }
                        if (!verified.isDone()) {
                            display.timerExec(250, this);
                        }
                    }
                });
            } catch (Throwable t) {
                verified.completeExceptionally(t);
            }
        });
        try {
            String path = verified.get(4, TimeUnit.MINUTES);
            System.out.println("OOMPH_PROJECT_PAGE_TREE_VERIFIED: " + path
                    + " (real Oomph ProjectPage / Importer wizard)");
        } finally {
            display.syncExec(() -> {
                SetupWizardDialog dialog = dialogRef.get();
                if (dialog != null && dialog.getShell() != null && !dialog.getShell().isDisposed()) {
                    dialog.close();
                }
            });
        }
    }

    private static Tree findCatalogTree(Control control) {
        if (control instanceof Tree tree) {
            return tree;
        }
        if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                Tree found = findCatalogTree(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Table findStreamTable(Control control) {
        if (control instanceof Table table) {
            return table;
        }
        if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                Table found = findStreamTable(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean containsSandboxMain(Table table) {
        for (var item : table.getItems()) {
            if ("Sandbox Project".equals(item.getText(1)) && "Main".equals(item.getText(2))) {
                return true;
            }
        }
        return false;
    }

    private static String tableContents(Table table) {
        return Arrays.stream(table.getItems())
                .map(item -> item.getText(0) + " / " + item.getText(1) + " / " + item.getText(2))
                .collect(Collectors.joining("; "));
    }

    private static ToolItem findProjectAction(Control control, String key) {
        if (control instanceof ToolBar bar) {
            for (ToolItem item : bar.getItems()) {
                if (key.equals(item.getData("org.eclipse.swtbot.widget.key"))) {
                    return item;
                }
            }
        }
        if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                ToolItem found = findProjectAction(child, key);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static TreeItem findItem(TreeItem[] items, String text) {
        for (TreeItem item : items) {
            if (text.equals(item.getText())) {
                return item;
            }
        }
        return null;
    }

    private static String labels(TreeItem[] items) {
        return Arrays.stream(items).map(TreeItem::getText).collect(Collectors.joining(", "));
    }

    private static void expandItem(Tree tree, TreeItem item) {
        if (!item.getExpanded()) {
            item.setExpanded(true);
            Event event = new Event();
            event.item = item;
            tree.notifyListeners(SWT.Expand, event);
        }
    }

    private static void captureProjectPageScreenshot(Shell shell, Path path) throws Exception {
        var area = shell.getClientArea();
        require(area.width > 0 && area.height > 0, "ProjectPage screenshot has no visible client area");
        Image image = new Image(shell.getDisplay(), area.width, area.height);
        try {
            GC gc = new GC(shell);
            try {
                gc.copyArea(image, 0, 0);
            } finally {
                gc.dispose();
            }
            ImageLoader loader = new ImageLoader();
            loader.data = new org.eclipse.swt.graphics.ImageData[] { image.getImageData() };
            loader.save(path.toString(), SWT.IMAGE_PNG);
            require(Files.isRegularFile(path) && Files.size(path) > 0,
                    "Oomph ProjectPage screenshot was not saved: " + path);
        } finally {
            image.dispose();
        }
    }

    private static Set<String> setupTaskIDs(Resource resource) {
        Set<String> result = new TreeSet<>();
        var it = EcoreUtil.<EObject>getAllContents(resource, false);
        while (it.hasNext()) {
            EObject object = it.next();
            // Extension model classes may be dynamically loaded EObjects,
            // not Java SetupTask instances. Oomph serializes iD as XML "id".
            var idFeature = object.eClass().getEStructuralFeature("iD");
            if (idFeature != null && object.eGet(idFeature) instanceof String id && !id.isBlank()) {
                result.add(id);
            }
        }
        return result;
    }

    /** An old setup without xsi:schemaLocation must actually fail cold loading. */
    private static void verifyBrokenCatalogFails(Path root) throws Exception {
        String original = Files.readString(root.resolve("sandbox_oomph/sandboxproject.setup"));
        String broken = original.replaceFirst("(?s)\\s+xsi:schemaLocation=\"[^\"]*\"", "");
        require(!broken.equals(original), "The positive fixture must declare extension schemas");

        ResourceSet isolated = createCoreOnlyResourceSet();
        Resource brokenResource = isolated.createResource(URI.createURI(ENTRY));
        boolean rejected;
        try {
            brokenResource.load(new ByteArrayInputStream(broken.getBytes(StandardCharsets.UTF_8)),
                    isolated.getLoadOptions());
            rejected = !brokenResource.getErrors().isEmpty()
                    || !setupTaskIDs(brokenResource).containsAll(ESSENTIAL_TASKS);
        } catch (Exception ex) {
            rejected = true;
        }
        require(rejected, "Regressed pre-fix catalog unexpectedly passed the cold-model test");
        System.out.println("OOMPH_PRE_FIX_REGRESSION_REJECTED");
    }

    private static ResourceSet createCoreOnlyResourceSet() {
        ResourceSet isolated = new ResourceSetImpl();
        EPackageRegistryImpl coreOnly = new EPackageRegistryImpl();
        coreOnly.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
        coreOnly.put(BasePackage.eNS_URI, BasePackage.eINSTANCE);
        coreOnly.put(SetupPackage.eNS_URI, SetupPackage.eINSTANCE);
        coreOnly.put(SetupP2Package.eNS_URI, SetupP2Package.eINSTANCE);
        isolated.setPackageRegistry(coreOnly);
        SetupCoreUtil.configureResourceSet(isolated);
        return isolated;
    }

    private void verify() throws Exception {
        Path root = Path.of(System.getProperty("sandbox.oomph.root"));
        Path run = root.resolve("sandbox_oomph/target/oomph-runtime");
        Path clone = run.resolve("checkout");
        boolean update = "update".equals(System.getProperty("sandbox.oomph.phase"));
        int attempt = Integer.getInteger("sandbox.oomph.attempt", 0);
        var workspace = ResourcesPlugin.getWorkspace();
        var monitor = new NullProgressMonitor() {
            @Override public void subTask(String name) {
                if (name != null && !name.isBlank()) {
                    System.out.println("Oomph: " + name);
                }
            }
            @Override public void setTaskName(String name) { subTask(name); }
        };
        verifyColdCatalogLoad(root);
        if (!update && attempt == 0) {
            verifyPublicCatalogMirror();
            verifyProjectPageTree(run);
        }
        ResourceSet rs = SetupCoreUtil.createResourceSet();
        System.out.println("Loading and validating the official catalog and candidate models");
        rs.getURIConverter().getURIMap().put(URI.createURI(ENTRY),
                URI.createFileURI(root.resolve("sandbox_oomph/sandboxproject.setup").toString()));
        ProjectCatalog catalog = (ProjectCatalog) rs.getEObject(URI.createURI(
                "index:/org.eclipse.setup#//@projectCatalogs[name='com.github']"), true);
        require(catalog != null && !catalog.eIsProxy(), "Official Github Projects catalog is unavailable");
        Project project = null;
        // Resolve only Sandbox; the catalog contains unrelated external repositories.
        var entries = (org.eclipse.emf.ecore.util.InternalEList<Project>) catalog.getProjects();
        for (int i = 0; i < entries.size(); i++) {
            Project candidate = entries.basicGet(i);
            URI proxy = ((InternalEObject) candidate).eProxyURI();
            if (proxy != null && ENTRY.equals(proxy.trimFragment().toString())) {
                project = catalog.getProjects().get(i);
                break;
            }
        }
        require(project != null && !project.eIsProxy(), "Official catalog entry no longer resolves");
        validate(project.eResource());
        for (String file : List.of("sandbox.setup", "sandbox-installer.setup",
                "jdt-migration-qa.setup", "jdt-migration-qa.configuration.setup")) {
            validate(rs.getResource(URI.createFileURI(root.resolve("sandbox_oomph/" + file).toString()), true));
        }
        ProductVersion sdk = (ProductVersion) rs.getEObject(URI.createURI("index:/org.eclipse.setup"
                + "#//@productCatalogs[name='org.eclipse.applications']/@products[name='eclipse.platform.sdk']"
                + "/@versions[name='4.41']"), true);
        require(sdk != null && !sdk.eIsProxy(), "Official SDK 4.41 product is unavailable");
        var stream = project.getStreams().stream().filter(s -> "main".equals(s.getName())).findFirst().orElseThrow();
        // Exercise the candidate branch through the real GitCloneTask; public setup still tracks main.
        var contents = project.eAllContents();
        while (contents.hasNext()) {
            if (contents.next() instanceof GitCloneTask git) {
                require("https://github.com/carstenartur/sandbox.git".equals(git.getRemoteURI()), "Public clone URL changed");
                git.setCheckoutBranch(System.getProperty("sandbox.oomph.ref"));
                git.setRemoteURI(System.getProperty("sandbox.oomph.repository", git.getRemoteURI()));
            }
        }
        SetupContext context = SetupContext.create(sdk, stream);
        Map<String, String> values = Map.ofEntries(
                Map.entry("git.clone.sandbox.location", clone.toString()),
                Map.entry("jre.location-21", System.getProperty("java.home")),
                Map.entry("jre.location-25", System.getProperty("java.home")),
                Map.entry("installation.location", run.toString()),
                Map.entry("installation.relativeProductFolder", "eclipse"),
                Map.entry("workspace.location", workspace.getRoot().getLocation().toOSString()),
                Map.entry("oomph.update.url", "https://download.eclipse.org/oomph/updates/release/latest/"),
                Map.entry("github.user.id", "anonymous"),
                Map.entry("github.author.name", "Oomph verification"),
                Map.entry("github.author.email", "oomph-verification@example.invalid"));
        for (var value : values.entrySet()) {
            VariableTask task = SetupFactory.eINSTANCE.createVariableTask();
            task.setName(value.getKey());
            task.setValue(value.getValue());
            context.getUser().getSetupTasks().add(task);
        }
        rs.createResource(URI.createFileURI(run.resolve("eclipse/configuration/org.eclipse.oomph.setup/installation.setup").toString()))
                .getContents().add(context.getInstallation());
        rs.createResource(URI.createFileURI(run.resolve("workspace/.metadata/.plugins/org.eclipse.oomph.setup/workspace.setup").toString()))
                .getContents().add(context.getWorkspace());
        rs.createResource(URI.createFileURI(run.resolve("user.setup").toString()))
                .getContents().add(context.getUser());
        var sentinel = workspace.getRoot().getProject("UserOwnedProject");
        if (update && attempt == 0) {
            require(sentinel.exists(), "User project was not persisted across restart");
            var missing = workspace.getRoot().getProject("sandbox_distribution_verify");
            require(missing.exists(), "Fresh setup did not import distribution verification");
            Path projectLocation = missing.getLocation().toFile().toPath();
            byte[] pomBeforeRemoval = Files.readAllBytes(projectLocation.resolve("pom.xml"));
            // EGit 7.8 deletes provider metadata during PRE_DELETE while an open
            // project can still be decorated. Close first so it is inaccessible
            // before that notification (upstream EGit fix 31d647e073ef).
            missing.close(monitor);
            require(!missing.isAccessible(), "Recovery fixture must be closed before removal");
            missing.delete(false, true, monitor);
            require(!missing.exists(), "Recovery fixture must actually leave the workspace");
            require(Arrays.equals(pomBeforeRemoval, Files.readAllBytes(projectLocation.resolve("pom.xml"))),
                    "Removing the workspace project must preserve its Maven source");
        } else if (!sentinel.exists()) {
            require(!update && attempt == 0, "User project was lost across an IDE restart");
            sentinel.create(monitor);
            sentinel.open(monitor);
            Files.writeString(Path.of(sentinel.getLocation().toOSString(), "keep.txt"), "user content");
        }
        var callback = new UICallback(UIUtil.getShell(), "Sandbox Oomph verification") {
            @Override public void information(boolean async, String message) { System.out.println(message); }
            @Override public boolean question(String message) {
                throw new AssertionError("Unexpected setup confirmation: " + message);
            }
        };
        var performer = SetupTaskPerformer.create(rs.getURIConverter(), new SetupPrompter() {
            @Override public OS getOS() { return OS.INSTANCE; }
            @Override public String getVMPath() { return Path.of(System.getProperty("java.home"), "bin/java").toString(); }
            @Override public UserCallback getUserCallback() { return callback; }
            @Override public String getValue(VariableTask variable) { return null; }
            @Override public boolean promptVariables(List<? extends SetupTaskContext> performers) {
                var unresolved = performers.stream()
                        .flatMap(p -> ((SetupTaskPerformer) p).getUnresolvedVariables().stream()).toList();
                for (var variable : unresolved) {
                    String value = values.get(variable.getName());
                    require(value != null, "Unexpected setup question: " + variable);
                    variable.setValue(value);
                }
                return true;
            }
        }, update ? Trigger.MANUAL : Trigger.STARTUP, context, false);
        require(performer != null, "Setup was cancelled");
        String expectedCommit = System.getProperty("sandbox.oomph.commit", "");
        if (!expectedCommit.isEmpty()) {
            // The real clone task follows the candidate branch, which can advance while CI runs.
            // Select the requested commit before any target, SDK or project import reads its files.
            var tasks = performer.getTriggeredSetupTasks();
            int cloneIndex = java.util.stream.IntStream.range(0, tasks.size())
                    .filter(i -> tasks.get(i) instanceof GitCloneTask).findFirst().orElseThrow();
            var cloneTask = (GitCloneTask) tasks.get(cloneIndex);
            // A concrete named task also participates in Oomph's EMF label-provider lifecycle.
            var pin = new CompoundTaskImpl() {
                @Override public int getPriority() { return cloneTask.getPriority(); }
                @Override public boolean isNeeded(SetupTaskContext taskContext) { return true; }
                @Override public void perform(SetupTaskContext taskContext) throws Exception {
                    CandidateGitRevision.checkout(clone, cloneTask.getRemoteURI(), expectedCommit);
                    taskContext.log("Checked out exact candidate commit " + expectedCommit);
                }
            };
            pin.setID("sandbox.candidate.commit");
            pin.setName("Select exact candidate commit");
            pin.setDescription("Select the exact verified candidate before importing its projects");
            tasks.add(cloneIndex + 1, pin);
        }
        // The regular wizard supplies this callback. This disposable batch
        // installation accepts development-tool licenses without a dialog.
        performer.put(ILicense.class, Confirmer.ACCEPT);
        require(run.resolve("eclipse").equals(performer.getProductLocation().toPath()),
                "Oomph must configure the actual test installation: " + performer.getProductLocation());
        performer.setProgress(new ProgressLog() {
            @Override public boolean isCanceled() { return monitor.isCanceled(); }
            @Override public void log(String line) { System.out.println(line); }
            @Override public void log(String line, Severity severity) { log(severity + ": " + line); }
            @Override public void log(String line, boolean filter) { log(line); }
            @Override public void log(String line, boolean filter, Severity severity) { log(line, severity); }
            @Override public void log(IStatus status) { log(status.toString()); }
            @Override public void log(Throwable t) { t.printStackTrace(); }
            @Override public void task(SetupTask task) {
                activeSetupTask = task.eClass().getName();
                if ("MavenImportTask".equals(activeSetupTask) || "ProjectsImportTask".equals(activeSetupTask)) {
                    require("false".equals(System.getProperty("pde.addTransitiveDependenciesWithForbiddenAccess")),
                            "The IDE must restart with the setup's PDE classpath setting before importing projects");
                }
                log("Oomph task: " + task);
            }
            @Override public void setTerminating() { }
        });
        System.out.println("Executing Oomph " + (update ? "MANUAL" : "STARTUP") + " tasks");
        // A running workbench supplies interactive p2 trust dialogs, independently
        // of the wizard's license callback. Reuse the director's batch service for
        // this disposable installation, with an exact digest pin for legacy JAXB.
        var agent = P2Util.getCurrentProvisioningAgent();
        var previousUI = agent.getService(UIServices.class);
        var batchUI = new BatchTrustService();
        agent.registerService(UIServices.SERVICE_NAME, batchUI);
        try {
            performer.perform(monitor);
        } finally {
            agent.unregisterService(UIServices.SERVICE_NAME, batchUI);
            if (previousUI != null) {
                agent.registerService(UIServices.SERVICE_NAME, previousUI);
            }
        }
        awaitWorkspaceJobs(monitor);
        require(performer.hasSuccessfullyPerformed(), "Setup did not complete");
        workspace.save(true, monitor);
        if (!performer.getRestartReasons().isEmpty()) {
            Properties result = new Properties();
            result.setProperty("result", "restart");
            result.setProperty("reasons", performer.getRestartReasons().toString());
            saveResult(run, update, result);
            return;
        }
        System.out.println("Checking imported projects, target and workspace build markers");
        require(Files.readString(Path.of(sentinel.getLocation().toOSString(), "keep.txt")).equals("user content"),
                "Setup changed user-owned project content");
        require(!workspace.getRoot().getProject("central").exists(), "The root Eclipse project must retain its sandbox name");
        for (String name : List.of("sandbox", "sandbox_common_core", "sandbox-functional-converter-core", "sandbox_common",
                "sandbox_functional_converter", "sandbox_functional_converter_test", "sandbox_int_to_enum",
                "sandbox_int_to_enum_help", "sandbox_distribution_verify", "sandbox_oomph", "sandbox_target")) {
            require(workspace.getRoot().getProject(name).isOpen(), "Missing imported project: " + name);
        }
        require(Arrays.stream(workspace.getRoot().getProjects()).noneMatch(p -> p.getLocation() != null
                && p.getLocation().toOSString().startsWith(clone.resolve(".github").toString())),
                "CI fixture must not be imported into the contributor workspace");
        var ee = JavaRuntime.getExecutionEnvironmentsManager().getEnvironment("JavaSE-25");
        require(ee != null && ee.getCompatibleVMs().length > 0, "JavaSE-25 is not configured");
        var bundleContext = FrameworkUtil.getBundle(ITargetPlatformService.class).getBundleContext();
        var reference = bundleContext.getServiceReference(ITargetPlatformService.class);
        require(reference != null, "PDE target service is unavailable");
        var service = bundleContext.getService(reference);
        var target = service.getWorkspaceTargetDefinition();
        require("target platform for sandbox".equals(target.getName()), "Wrong active target: " + target.getName());
        require(target.isResolved() && target.getStatus().isOK(), "Unresolved target: " + target.getStatus());
        bundleContext.ungetService(reference);
        var gitSearchHost = workspace.getRoot().getProject("sandbox_extra_search");
        var gitSearchTests = workspace.getRoot().getProject("sandbox_extra_search_test");
        require(gitSearchHost.isOpen() && gitSearchTests.isOpen(),
                "Oomph must import the Git search plug-in and its test fragment");
        require(gitSearchTests.hasNature(JavaCore.NATURE_ID) && gitSearchTests.hasNature("org.eclipse.pde.PluginNature"),
                "The Git search tests must be a Java/PDE project");
        if (update) {
            // Exercise Maven > Update Project on the fragment that reported a missing host JAR.
            MavenPlugin.getProjectConfigurationManager().updateProjectConfiguration(gitSearchTests, monitor);
        }
        // Saving the workspace and reading its target can enqueue more work.
        // Inspect markers only after those operations have also settled.
        awaitWorkspaceJobs(monitor);
        for (String name : List.of("sandbox_triggerpattern", "sandbox_usage_view")) {
            var importedProject = workspace.getRoot().getProject(name);
            require(MavenPlugin.getMavenProjectRegistry().getProject(importedProject) != null,
                    "Missing imported Maven project: " + name);
            var javaProject = JavaCore.create(importedProject);
            for (var entry : javaProject.getRawClasspath()) {
                if ("org.eclipse.m2e.MAVEN2_CLASSPATH_CONTAINER".equals(entry.getPath().toPortableString())) {
                    var container = JavaCore.getClasspathContainer(entry.getPath(), javaProject);
                    require(container != null, "Unresolved Maven classpath in " + name);
                    for (var dependency : container.getClasspathEntries()) {
                        String filename = dependency.getPath().lastSegment();
                        require(filename == null || !filename.startsWith("org.eclipse.pde.api.tools.annotations-"),
                                "SpotBugs-only Maven dependency on " + name + " classpath: " + dependency.getPath());
                    }
                }
            }
        }
        var errors = Arrays.stream(workspace.getRoot().findMarkers(IMarker.PROBLEM, true, IResource.DEPTH_INFINITE))
                .filter(m -> m.getAttribute(IMarker.SEVERITY, 0) == IMarker.SEVERITY_ERROR)
                .map(m -> m.getResource().getFullPath() + ": " + m.getAttribute(IMarker.MESSAGE, ""))
                .collect(Collectors.toCollection(TreeSet::new));
        if (!errors.isEmpty()) {
            System.out.println("Workspace automatic refresh: "
                    + org.eclipse.core.runtime.Platform.getPreferencesService()
                            .getBoolean(ResourcesPlugin.PI_RESOURCES, ResourcesPlugin.PREF_AUTO_REFRESH, false, null));
            var mathSdkLibrary = workspace.getRoot().getProject("sandbox_math_cleanup")
                    .getFile("lib/regelsuche-optimization-sdk.jar");
            var mathSdkLocation = mathSdkLibrary.getLocation();
            System.out.println("Expected mathematics SDK " + mathSdkLibrary.getFullPath()
                    + ": resource=" + mathSdkLibrary.exists() + ", localFile="
                    + (mathSdkLocation != null && Files.isRegularFile(mathSdkLocation.toFile().toPath())));
            for (String name : List.of("sandbox_math_cleanup", "sandbox_math_cleanup_test")) {
                var mathProject = JavaCore.create(workspace.getRoot().getProject(name));
                System.out.println("Mathematics raw classpath " + name + ": "
                        + Arrays.toString(mathProject.getRawClasspath()));
                System.out.println("Mathematics resolved classpath " + name + ": "
                        + Arrays.toString(mathProject.getResolvedClasspath(true)));
                for (var entry : mathProject.getRawClasspath()) {
                    if (entry.getEntryKind() == org.eclipse.jdt.core.IClasspathEntry.CPE_LIBRARY) {
                        var resource = workspace.getRoot().getFile(entry.getPath());
                        var location = resource.getLocation();
                        System.out.println("Mathematics library " + resource.getFullPath()
                                + ": resource=" + resource.exists() + ", localFile="
                                + (location != null && Files.isRegularFile(location.toFile().toPath())));
                    }
                }
                for (String typeName : List.of("de.regelsuche.sdk.optimization.NumericKind",
                        "de.regelsuche.sdk.optimization.NumericOperation")) {
                    var type = mathProject.findType(typeName);
                    System.out.println("Mathematics type " + name + ": " + typeName + " -> "
                            + (type == null ? null : type.getAncestor(IJavaElement.PACKAGE_FRAGMENT_ROOT).getPath()));
                }
            }
            for (String name : List.of("sandbox-ast-api", "sandbox-functional-converter-core", "sandbox_common_core",
                    "sandbox_tools", "sandbox_use_general_type")) {
                var imported = workspace.getRoot().getProject(name);
                var manifest = org.eclipse.pde.internal.core.project.PDEProject.getManifest(imported);
                var location = manifest.getLocation();
                var model = org.eclipse.pde.core.plugin.PluginRegistry.findModel(imported);
                System.out.println("Generated bundle " + name + ": manifest=" + manifest.getFullPath()
                        + ", resource=" + manifest.exists() + ", localFile=" + (location != null && location.toFile().isFile())
                        + ", model=" + (model == null ? null : model.getPluginBase().getId()));
                if (model != null) {
                    var description = model.getBundleDescription();
                    System.out.println("Resolver " + name + ": enabled=" + model.isEnabled()
                            + ", description=" + description
                            + ", resolved=" + (description != null && description.isResolved()));
                    if (description != null) {
                        var state = description.getContainingState();
                        System.out.println("Resolver AST suppliers for " + name + ": "
                                + (state == null ? null : Arrays.toString(state.getBundles("org.sandbox.ast.api"))));
                        for (var required : description.getRequiredBundles()) {
                            if ("org.sandbox.ast.api".equals(required.getName())) {
                                System.out.println("Resolver AST requirement for " + name + ": " + required
                                        + ", supplier=" + required.getSupplier());
                            }
                        }
                    }
                }
            }
            System.out.println("Pending workspace jobs: " + Arrays.toString(Job.getJobManager().find(null)));
        }
        require(errors.isEmpty(), "Workspace build errors:\n" + String.join("\n", errors));
        var gitSearchView = JavaCore.create(gitSearchTests)
                .findType("org.sandbox.jdt.internal.ui.search.gitindex.GitSearchView");
        require(gitSearchView != null && gitSearchHost.equals(gitSearchView.getJavaProject().getProject()),
                "Git search tests must resolve GitSearchView from their workspace host");
        System.out.println("Git search fragment resolves workspace host: " + gitSearchView.getPath());
        require(workspace.isAutoBuilding(), "Setup did not restore automatic workspace builds");
        // A marker-free import is insufficient if no build ran. Verify the
        // generated-bundle providers and the consumers from the stale-wiring
        // regression were compiled by Oomph's normal post-setup auto build.
        for (var compiledType : Map.of(
                "sandbox-ast-api", "org/sandbox/ast/api/expr/ASTExpr.class",
                "sandbox-ast-api-jdt", "org/sandbox/ast/api/jdt/JDTConverter.class",
                "sandbox-functional-converter-core", "org/sandbox/functional/core/builder/StreamCodeBuilder.class",
                "sandbox_tools", "org/sandbox/jdt/internal/corext/fix/helper/CheckNodeForValidReferences.class",
                "sandbox_use_general_type", "org/sandbox/jdt/internal/corext/fix/UseGeneralTypeFixCore.class",
                "sandbox_functional_converter", "org/sandbox/jdt/internal/corext/fix/UseFunctionalCallFixCore.class")
                .entrySet()) {
            var javaProject = JavaCore.create(workspace.getRoot().getProject(compiledType.getKey()));
            var output = workspace.getRoot().getFile(javaProject.getOutputLocation().append(compiledType.getValue()));
            require(output.exists(), "Setup did not compile " + output.getFullPath());
        }
        // Neither direct fragment requirements nor PDE's forbidden transitive
        // expansion may leak the server's unpacked Maven runtime into JDT indexing.
        for (String name : List.of("sandbox_cleanup_application", "sandbox_cleanup_application_test")) {
            var application = JavaCore.create(workspace.getRoot().getProject(name));
            for (var entry : application.getResolvedClasspath(true)) {
                String segment = entry.getPath().lastSegment();
                require(segment == null || !segment.startsWith("org.eclipse.m2e.maven.runtime_"),
                        "Server runtime leaked into " + name + " classpath: " + entry.getPath());
            }
        }
        var cleanupApplication = JavaCore.create(workspace.getRoot().getProject("sandbox_cleanup_application"));
        require(cleanupApplication.findType("org.sandbox.jdt.triggerpattern.git.UnifiedDiffFormatter") != null,
                "Cleanup application cannot resolve Sandbox Common Core");
        require(cleanupApplication.findType("org.eclipse.jdt.core.IJavaProject") != null,
                "Cleanup application cannot resolve JDT Core from the Eclipse target");
        for (var entry : cleanupApplication.getResolvedClasspath(true)) {
            String jar = entry.getPath().lastSegment();
            require(jar == null || !(jar.startsWith("org.eclipse.jdt.core-") || jar.startsWith("org.eclipse.jgit-")),
                    "Maven copies of Eclipse bundles leaked into the cleanup application: " + entry.getPath());
        }
        // A fragment compiles against a workspace host project, while binary
        // Tycho tests use the host bundle's classpath. Check the IDE model too.
        var mathHost = JavaCore.create(workspace.getRoot().getProject("sandbox_math_cleanup"));
        var mathTests = JavaCore.create(workspace.getRoot().getProject("sandbox_math_cleanup_test"));
        String sdkType = "de.regelsuche.sdk.optimization.NumericOperation";
        var hostSdkType = mathHost.findType(sdkType);
        var testSdkType = mathTests.findType(sdkType);
        require(hostSdkType != null, "Mathematics host cannot resolve its private SDK: " + sdkType);
        require(testSdkType != null, "Mathematics test fragment cannot resolve the host SDK: " + sdkType);
        var hostSdkRoot = hostSdkType.getAncestor(IJavaElement.PACKAGE_FRAGMENT_ROOT).getPath();
        var testSdkRoot = testSdkType.getAncestor(IJavaElement.PACKAGE_FRAGMENT_ROOT).getPath();
        require(hostSdkRoot.equals(testSdkRoot), "Host and fragment must use the same SDK: "
                + hostSdkRoot + " != " + testSdkRoot);
        System.out.println("Mathematics workspace SDK: " + hostSdkRoot);
        var launchFile = workspace.getRoot().getProject("sandbox_product").getFile("sandbox.product.launch");
        var launch = DebugPlugin.getDefault().getLaunchManager().getLaunchConfiguration(launchFile);
        var launchModels = BundleLauncherHelper.getMergedBundleMap(launch, false).keySet();
        require(launchModels.stream().anyMatch(m -> "sandbox_int_to_enum".equals(m.getPluginBase().getId())
                && m.getUnderlyingResource() != null), "Development launch must include workspace cleanup plug-ins");
        var validation = new LaunchValidationOperation(launch, launchModels);
        validation.run(monitor);
        require(!validation.isEmpty() && !validation.hasErrors(), "Invalid development launch: "
                + validation.getInput().entrySet().stream()
                        .map(e -> e.getKey() + ": " + Arrays.toString(e.getValue())).collect(Collectors.joining("\n")));
        try (var repository = new FileRepositoryBuilder().setGitDir(clone.resolve(".git").toFile()).build()) {
            require(System.getProperty("sandbox.oomph.repository", "https://github.com/carstenartur/sandbox.git").equals(repository.getConfig().getString("remote", "origin", "url")),
                    "Unexpected cloned repository");
            require(expectedCommit.isEmpty() || expectedCommit.equals(repository.resolve("HEAD").name()),
                    "The clone must contain the exact candidate commit: " + expectedCommit
                    + "; actual HEAD: " + repository.resolve("HEAD").name());
        }
        var workingSets = PlatformUI.getWorkbench().getWorkingSetManager();
        require(workingSets.getWorkingSet("Sandbox Core") != null, "Missing dynamic working sets");
        Properties result = new Properties();
        result.setProperty("result", "passed");
        result.setProperty("projects", Integer.toString(workspace.getRoot().getProjects().length));
        result.setProperty("target", target.getName());
        result.setProperty("mathSdk", hostSdkRoot.toString());
        saveResult(run, update, result);
        System.out.println("OOMPH VERIFIED: " + result);
    }

    private static void awaitWorkspaceJobs(org.eclipse.core.runtime.IProgressMonitor monitor) throws InterruptedException {
        // PDE classpath updates and workspace builds can schedule each other.
        // The enclosing JUnit process timeout bounds the wait and dumps threads.
        var jobs = Job.getJobManager();
        var families = List.of(PluginModelManager.class, ResourcesPlugin.FAMILY_MANUAL_BUILD,
                ResourcesPlugin.FAMILY_AUTO_BUILD);
        do {
            for (Object family : families) {
                jobs.join(family, monitor);
            }
        } while (Arrays.stream(jobs.find(null)).anyMatch(job -> families.stream().anyMatch(job::belongsTo)));
    }

    static final class BatchTrustService extends AvoidTrustPromptService {
        // Published SHA-512 in Eclipse WTP R3.41.0's artifacts.xml.xz (see ARCHITECTURE.md).
        private static final String JAXB_SHA512 =
                "b64f727cfc2f524b74f633fac524f66fb84987ca42427fb0a5d3bc438f135ff1b530d5"
                + "dc00e60dad7902ff5448d3acddea601f7c16533b57ad87b2d8f8398a97";

        BatchTrustService() {
            super(true, true, Set.of(java.net.URI.create("https://download.eclipse.org"),
                    java.net.URI.create("https://archive.eclipse.org")), null, null);
        }

        @Override
        public TrustInfo getTrustInfo(Map<List<Certificate>, Set<IArtifactKey>> chains,
                Map<PGPPublicKey, Set<IArtifactKey>> keys, Set<IArtifactKey> unsigned,
                Map<IArtifactKey, File> files) {
            TrustInfo trust = super.getTrustInfo(chains, keys, unsigned, files);
            if (unsigned == null || unsigned.isEmpty()) {
                return trust;
            }
            for (IArtifactKey artifact : unsigned) {
                require(isPinnedJaxb(artifact, files.get(artifact)),
                        "Unexpected unsigned p2 artifact: " + artifact);
            }
            System.out.println("Verified the pinned unsigned Eclipse JAXB artifact by SHA-512");
            return new TrustInfo(Arrays.asList(trust.getTrustedCertificates()), trust.getTrustedPGPKeys(), false, true);
        }

        private static boolean isPinnedJaxb(IArtifactKey artifact, File file) {
            if (!"osgi.bundle".equals(artifact.getClassifier()) || !"jakarta.xml.bind".equals(artifact.getId())
                    || !"2.3.3.v20201118-1818".equals(artifact.getVersion().toString()) || file == null) {
                return false;
            }
            try {
                var digest = MessageDigest.getInstance("SHA-512");
                try (var in = new DigestInputStream(Files.newInputStream(file.toPath()), digest)) {
                    in.transferTo(java.io.OutputStream.nullOutputStream());
                }
                return JAXB_SHA512.equals(HexFormat.of().formatHex(digest.digest()));
            } catch (Exception e) {
                throw new IllegalStateException("Cannot verify the pinned JAXB artifact", e);
            }
        }
    }

    private static void saveResult(Path run, boolean update, Properties result) throws Exception {
        result.setProperty("deferredStartup.completed", Boolean.toString(deferredStartupCompleted));
        try (var out = Files.newOutputStream(run.resolve(update ? "update.properties" : "fresh.properties"))) {
            result.store(out, "Real Oomph workspace verification");
        }
        System.out.println("Oomph workspace result: " + result);
    }

    private static void validate(Resource resource) {
        require(resource.getErrors().isEmpty(), resource.getURI() + ": " + resource.getErrors());
        for (EObject object : resource.getContents()) {
            Diagnostic diagnostic = Diagnostician.INSTANCE.validate(object);
            require(diagnostic.getSeverity() < Diagnostic.ERROR, resource.getURI() + ": " + diagnostic);
            if (object instanceof Configuration config) {
                require(config.getInstallation() != null && config.getWorkspace() != null,
                        "Configuration must contain both installation and workspace");
                require(!config.getInstallation().getProductVersion().eIsProxy(), "Unresolved product reference");
                require(!config.getWorkspace().getStreams().get(0).eIsProxy(), "Unresolved project stream");
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    @Override
    public void stop() {
        if (PlatformUI.isWorkbenchRunning()) {
            PlatformUI.getWorkbench().getDisplay().asyncExec(() -> PlatformUI.getWorkbench().close());
        }
    }
}
