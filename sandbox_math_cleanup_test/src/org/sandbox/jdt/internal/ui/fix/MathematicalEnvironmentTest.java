package org.sandbox.jdt.internal.ui.fix;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IJavaElementDelta;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jdt.core.JavaCore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MathematicalEnvironmentTest {
 @Test void structuralFingerprintDebitsContentAndTraversal(@TempDir Path directory) throws Exception {
  Path file=directory.resolve("Dependency.class");Files.write(file,new byte[131072]);
  var used=new java.util.concurrent.atomic.AtomicLong();
  assertEquals(MathematicalEnvironment.binaryFingerprint(file),MathematicalEnvironment.binaryFingerprint(file,null,used::addAndGet));
  assertTrue(used.get()>=2048,"Every binary byte is covered by the charged 64-byte chunks");
  assertThrows(IllegalArgumentException.class,()->MathematicalEnvironment.binaryFingerprint(directory,null,amount->{
   if(amount>0)throw new IllegalArgumentException("inspection exhausted");
  }));
 }
 @Test void contentReadsAndDirectoryTraversalRespectCancellation(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
  var file=directory.resolve("Dependency.class");java.nio.file.Files.write(file,new byte[262144]);
  var reads=new java.util.concurrent.atomic.AtomicInteger();var fileMonitor=new org.eclipse.core.runtime.NullProgressMonitor(){@Override public boolean isCanceled(){return reads.incrementAndGet()>=6;}};
  assertThrows(org.eclipse.core.runtime.OperationCanceledException.class,()->MathematicalEnvironment.binaryFingerprint(file,fileMonitor));assertEquals(6,reads.get());
  for(int index=0;index<12;index++)java.nio.file.Files.createDirectory(directory.resolve("package"+index));
  var visits=new java.util.concurrent.atomic.AtomicInteger();var directoryMonitor=new org.eclipse.core.runtime.NullProgressMonitor(){@Override public boolean isCanceled(){return visits.incrementAndGet()>=7;}};
  assertThrows(org.eclipse.core.runtime.OperationCanceledException.class,()->MathematicalEnvironment.binaryFingerprint(directory,directoryMonitor));assertEquals(7,visits.get());
 }
 @Test void canceledCaptureAndFinalMatchingPropagateCancellation() {
  var monitor=new org.eclipse.core.runtime.NullProgressMonitor();monitor.setCanceled(true);
  assertThrows(org.eclipse.core.runtime.OperationCanceledException.class,()->MathematicalEnvironment.capture(null,monitor));
  assertThrows(org.eclipse.core.runtime.OperationCanceledException.class,()->new MathematicalEnvironment.Snapshot("ignored",Map.of()).matches(null,monitor));
 }
 @Test void foregroundBindingKeyDoesNotReadBinaryResources() throws Exception {
  var entry=(org.eclipse.jdt.core.IClasspathEntry)Proxy.newProxyInstance(IJavaElement.class.getClassLoader(),new Class<?>[]{org.eclipse.jdt.core.IClasspathEntry.class},
   (proxy,method,args)->switch(method.getName()){case "getEntryKind"->org.eclipse.jdt.core.IClasspathEntry.CPE_LIBRARY;case "toString"->"unreadable library";default->throw new AssertionError("Foreground path lookup: "+method);});
  var project=(org.eclipse.jdt.core.IJavaProject)Proxy.newProxyInstance(IJavaElement.class.getClassLoader(),new Class<?>[]{org.eclipse.jdt.core.IJavaProject.class},
   (proxy,method,args)->switch(method.getName()) {case "getHandleIdentifier"->"=Foreground";case "exists"->true;case "getOptions"->Map.of();case "getOutputLocation"->org.eclipse.core.runtime.IPath.fromPortableString("/Foreground/bin");case "getRawClasspath","getResolvedClasspath"->new org.eclipse.jdt.core.IClasspathEntry[]{entry};default->throw new AssertionError(method);});
  var field=MathematicalEnvironment.class.getDeclaredField("listening");field.setAccessible(true);boolean prior=field.getBoolean(null);field.setBoolean(null,true);
  try { assertEquals(MathematicalEnvironment.captureStructure(project),MathematicalEnvironment.captureStructure(project)); }
  finally { field.setBoolean(null,prior); }
 }
 @Test void binaryRelativePathsArePartOfTheSnapshot(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
  var binary=directory.resolve("Before.class");java.nio.file.Files.write(binary,new byte[]{1});String before=MathematicalEnvironment.binaryFingerprint(directory);
  java.nio.file.Files.move(binary,directory.resolve("After.class"));assertNotEquals(before,MathematicalEnvironment.binaryFingerprint(directory));
 }
 @Test void missingAndSymbolicBinaryEntriesFailClosed(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
  assertThrows(java.io.IOException.class,()->MathematicalEnvironment.binaryFingerprint(directory.resolve("missing.jar")));
  var actual=directory.resolve("actual.jar");java.nio.file.Files.write(actual,new byte[]{1});var link=directory.resolve("alias.jar");java.nio.file.Files.createSymbolicLink(link,actual);
  assertThrows(java.io.IOException.class,()->MathematicalEnvironment.binaryFingerprint(link));assertThrows(java.io.IOException.class,()->MathematicalEnvironment.binaryFingerprint(directory));
 }
 @Test void absentManifestLibrariesHaveStableSnapshotsAndInvalidateOnCreationAndDeletion(@TempDir Path directory) throws Exception {
  try (var fixture=manifestProject(directory, "activation.jar lib/jna.jar lib/test-classes/")) {
   var project=fixture.project();
   var references=Arrays.stream(project.getResolvedClasspath(true))
     .filter(entry->entry.getReferencingEntry()!=null).toList();
   assertEquals(3, references.size(), "Exercise JDT's real MANIFEST Class-Path expansion");
   assertTrue(Arrays.stream(project.getRawClasspath()).allMatch(entry->entry.getReferencingEntry()==null));
   var absent=MathematicalEnvironment.capture(project);
   assertTrue(absent.matches(project));
   for (String relative : new String[] { "activation.jar", "lib/jna.jar", "lib/test-classes/" }) {
    Path target=directory.resolve(relative);
    Files.createDirectories(java.util.Objects.requireNonNull(target.getParent()));
    if (relative.endsWith("/")) Files.createDirectory(target);
    else writeJar(target, null);
    assertFalse(absent.matches(project), "A formerly absent entry now participates in class lookup: " + relative);
    var present=MathematicalEnvironment.capture(project);
    assertTrue(present.matches(project));
    Files.delete(target);
    assertFalse(present.matches(project), "Deleting a resolved binary invalidates its saved environment: " + relative);
    absent=MathematicalEnvironment.capture(project);
    assertTrue(absent.matches(project));
   }
  }
 }
 @Test void directlyConfiguredMissingLibraryStillFailsEvenWhenAlsoInAManifest(@TempDir Path directory) throws Exception {
  try (var fixture=manifestProject(directory, "activation.jar")) {
   var project=fixture.project();
   var raw=project.getRawClasspath();
   var missing=JavaCore.newLibraryEntry(IPath.fromOSString(directory.resolve("activation.jar").toString()), null, null);
   project.setRawClasspath(new IClasspathEntry[] { raw[0], missing }, null);
   assertThrows(CoreException.class, ()->MathematicalEnvironment.capture(project));
  }
 }
 @Test void missingManifestTargetBehindASymbolicParentFailsClosed(@TempDir Path directory) throws Exception {
  Path actual=Files.createDirectory(directory.resolve("actual"));
  Files.createSymbolicLink(directory.resolve("alias"), actual);
  try (var fixture=manifestProject(directory, "alias/absent.jar")) {
   assertThrows(CoreException.class, ()->MathematicalEnvironment.capture(fixture.project()));
  }
 }
 @Test void danglingManifestSymlinkAndNonDirectoryParentFailClosed(@TempDir Path directory) throws Exception {
  Files.createSymbolicLink(directory.resolve("dependency.jar"), directory.resolve("absent.jar"));
  try (var fixture=manifestProject(directory, "dependency.jar")) {
   assertThrows(CoreException.class, ()->MathematicalEnvironment.capture(fixture.project()));
  }
  Files.delete(directory.resolve("dependency.jar"));
  Files.write(directory.resolve("not-a-directory"), new byte[] { 1 });
  try (var fixture=manifestProject(directory, "not-a-directory/absent.jar")) {
   assertThrows(CoreException.class, ()->MathematicalEnvironment.capture(fixture.project()));
  }
 }
 private static ManifestProject manifestProject(Path directory, String references) throws Exception {
  Path library=directory.resolve("library.jar");
  writeJar(library, references);
  var resource=ResourcesPlugin.getWorkspace().getRoot().getProject("MathManifest-" + UUID.randomUUID());
  resource.create(null);
  resource.open(null);
  var description=resource.getDescription();
  description.setNatureIds(new String[] { JavaCore.NATURE_ID });
  resource.setDescription(description, null);
  var project=JavaCore.create(resource);
  project.setRawClasspath(new IClasspathEntry[] {
    JavaCore.newLibraryEntry(IPath.fromOSString(library.toString()), null, null) }, null);
  return new ManifestProject(project);
 }
 private static void writeJar(Path path, String references) throws Exception {
  var manifest=new Manifest();
  manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
  if (references!=null) manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, references);
  try (var jar=new JarOutputStream(Files.newOutputStream(path), manifest)) { jar.flush(); }
 }
 private record ManifestProject(IJavaProject project) implements AutoCloseable {
  @Override public void close() throws CoreException { project.getProject().delete(true, true, null); }
 }
 @Test void bodyOnlyFineGrainedSourceDeltasDoNotInvalidateOtherFiles() {
  assertFalse(MathematicalEnvironment.affectsBindings(delta(IJavaElement.COMPILATION_UNIT,IJavaElementDelta.CHANGED,
    IJavaElementDelta.F_CONTENT|IJavaElementDelta.F_FINE_GRAINED)));
 }
 @Test void memberSignaturesAndImportsInvalidateSavedBindings() {
  for(int type:new int[]{IJavaElement.METHOD,IJavaElement.FIELD,IJavaElement.IMPORT_DECLARATION})
   assertTrue(MathematicalEnvironment.affectsBindings(delta(type,IJavaElementDelta.CHANGED,IJavaElementDelta.F_CONTENT)));
 }
 @Test void addedTypesAndArchiveClasspathChangesInvalidateSavedBindings() {
  assertTrue(MathematicalEnvironment.affectsBindings(delta(IJavaElement.TYPE,IJavaElementDelta.ADDED,0)));
  for(int flag:new int[]{IJavaElementDelta.F_CLASSPATH_CHANGED,IJavaElementDelta.F_ARCHIVE_CONTENT_CHANGED,IJavaElementDelta.F_SUPER_TYPES})
   assertTrue(MathematicalEnvironment.affectsBindings(delta(IJavaElement.JAVA_PROJECT,IJavaElementDelta.CHANGED,flag)));
 }
 @Test void changedBinaryInAClasspathDirectoryInvalidatesBindings() {
  assertTrue(MathematicalEnvironment.affectsBindings(delta(IJavaElement.CLASS_FILE,IJavaElementDelta.CHANGED,IJavaElementDelta.F_CONTENT)));
 }
 @Test void mapDigestIsOrderIndependentButValuesAndKeysAreUnambiguous() {
  assertEquals(MathematicalEnvironment.digestOptions(Map.of("a","1","b","2")),MathematicalEnvironment.digestOptions(Map.of("b","2","a","1")));
  assertNotEquals(MathematicalEnvironment.digestOptions(Map.of("a","bc")),MathematicalEnvironment.digestOptions(Map.of("ab","c")));
 }
 @Test void privateWorkingCopyDescendantsDoNotInvalidatePrimaryBindings() {
  org.eclipse.jdt.core.ICompilationUnit privateUnit=(org.eclipse.jdt.core.ICompilationUnit)Proxy.newProxyInstance(
   IJavaElement.class.getClassLoader(),new Class<?>[]{org.eclipse.jdt.core.ICompilationUnit.class},
   (proxy,method,args)->switch(method.getName()) {case "isWorkingCopy"->true;case "equals"->false;default->null;});
  IJavaElement method=(IJavaElement)Proxy.newProxyInstance(IJavaElement.class.getClassLoader(),new Class<?>[]{IJavaElement.class},
   (proxy,called,args)->switch(called.getName()){case "getAncestor"->privateUnit;case "getElementType"->IJavaElement.METHOD;default->null;});
  IJavaElementDelta change=(IJavaElementDelta)Proxy.newProxyInstance(IJavaElementDelta.class.getClassLoader(),new Class<?>[]{IJavaElementDelta.class},
   (proxy,called,args)->switch(called.getName()){case "getElement"->method;case "getKind"->IJavaElementDelta.CHANGED;case "getFlags"->IJavaElementDelta.F_CONTENT;default->null;});
  assertFalse(MathematicalEnvironment.affectsBindings(change));
 }
 @Test void binaryContentChangesInvalidateEvenWhenMetadataIsPreserved(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
  var jar=directory.resolve("dependency.jar");java.nio.file.Files.write(jar,new byte[]{1,2,3});var timestamp=java.nio.file.Files.getLastModifiedTime(jar);
  String before=MathematicalEnvironment.binaryFingerprint(jar);java.nio.file.Files.write(jar,new byte[]{3,2,1});java.nio.file.Files.setLastModifiedTime(jar,timestamp);
  assertNotEquals(before,MathematicalEnvironment.binaryFingerprint(jar));
 }
 @Test void nestedClassContentsAreBoundWithoutRelyingOnDirectoryTimestamps(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
  var pack=java.nio.file.Files.createDirectories(directory.resolve("example"));var binary=pack.resolve("Dependency.class");java.nio.file.Files.write(binary,new byte[]{1,2,3});
  var timestamp=java.nio.file.Files.getLastModifiedTime(directory);String before=MathematicalEnvironment.binaryFingerprint(directory);
  java.nio.file.Files.write(binary,new byte[]{3,2,1});java.nio.file.Files.setLastModifiedTime(directory,timestamp);
  assertNotEquals(before,MathematicalEnvironment.binaryFingerprint(directory));
 }
 static IJavaElementDelta delta(int type,int kind,int flags) {
  IJavaElement element=(IJavaElement)Proxy.newProxyInstance(IJavaElement.class.getClassLoader(),new Class<?>[]{IJavaElement.class},
   (proxy,method,args)->method.getName().equals("getElementType")?type:null);
  return (IJavaElementDelta)Proxy.newProxyInstance(IJavaElementDelta.class.getClassLoader(),new Class<?>[]{IJavaElementDelta.class},
   (proxy,method,args)->switch(method.getName()) {
    case "getElement"->element;case "getKind"->kind;case "getFlags"->flags;
    case "getAffectedChildren"->new IJavaElementDelta[0];default->null;
   });
 }
}
