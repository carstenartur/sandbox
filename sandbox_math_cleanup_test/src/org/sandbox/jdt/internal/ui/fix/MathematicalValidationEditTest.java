/*******************************************************************************
 * Copyright (c) 2026 Carsten Hammer.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.sandbox.jdt.internal.ui.fix;
import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.eclipse.jdt.internal.corext.refactoring.util.TextEditUtil;
import org.eclipse.jface.text.Document;
import org.eclipse.ltk.core.refactoring.DocumentChange;
import org.eclipse.text.edits.*;
import org.junit.jupiter.api.Test;

class MathematicalValidationEditTest {
 @Test void copiedMergedChangesValidateBeforeAnyMutation() throws Exception {
  var current=new AtomicBoolean(true);var root=new MultiTextEdit();var replacement=new ReplaceEdit(1,2,"XY");
  root.addChild(MathematicalValidationEdit.guard(replacement,current::get));
  var merged=TextEditUtil.merge(root,new ReplaceEdit(5,1,"!"));var copy=merged.copy();
  var preview=new Document("abcdef");copy.copy().apply(preview);assertEquals("aXYde!",preview.get());
  current.set(false);var live=new Document("abcdef");
  assertThrows(MalformedTreeException.class,()->copy.apply(live));assertEquals("abcdef",live.get());
 }
 @Test void emptyInsertionCanBeDeselectedAndItsCopiedGuardRunsBeforeMutation() throws Exception {
  var current=new AtomicBoolean(true);
  var insertion=MathematicalValidationEdit.guard(new ReplaceEdit(3,0,"!"),current::get);
  var root=new MultiTextEdit();
  root.addChild(insertion);
  var document=new Document("abc");
  var change=new DocumentChange("insertion",document);
  change.setEdit(root);
  change.addTextEditGroup(new TextEditGroup("insertion",insertion));
  try {
   assertEquals("abc!",change.getPreviewContent(null));
   current.set(false);
   change.getTextEditChangeGroups()[0].setEnabled(false);
   assertEquals("abc",change.getPreviewContent(null));
   change.getTextEditChangeGroups()[0].setEnabled(true);
   assertThrows(MalformedTreeException.class,()->root.copy().apply(document));
   assertEquals("abc",document.get());
   current.set(true);
   var undo=root.copy().apply(document);
   assertEquals("abc!",document.get());
   current.set(false);
   undo.apply(document);
   assertEquals("abc",document.get());
  } finally {
   change.dispose();
  }
 }
 @Test void everyIndividuallySelectedReplacementRetainsItsGuard() {
  for(int offset: new int[]{0,2,5}) {
   var replacement=MathematicalValidationEdit.guard(new ReplaceEdit(offset,1,"changed"),()->false);
   var root=new MultiTextEdit();root.addChild(replacement);var document=new Document("abcdef");
   assertThrows(MalformedTreeException.class,()->root.copy().apply(document));assertEquals("abcdef",document.get());
  }
 }
 @Test void undoUsesTheCapturedInverseWithoutRevalidatingOldEvidence() throws Exception {
  var current=new AtomicBoolean(true);var root=new MultiTextEdit();var replacement=new ReplaceEdit(0,1,"longer");
  root.addChild(MathematicalValidationEdit.guard(replacement,current::get));
  var document=new Document("abc");var undo=root.apply(document);assertEquals("longerbc",document.get());
  current.set(false);undo.apply(document);assertEquals("abc",document.get());
 }
}
