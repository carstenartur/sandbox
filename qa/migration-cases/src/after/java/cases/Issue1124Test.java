/*
 * Copyright (c) 2026 Carsten Hammer and others.
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package cases;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.NoSuchFileException;

import org.hamcrest.CustomMatcher;
import org.junit.jupiter.api.Test;

public class Issue1124Test {
	private static final class MissingIndex extends CustomMatcher<NoSuchFileException> {
		MissingIndex() {
			super("the missing file is index.csv");
		}

		@Override
		public boolean matches(Object actual) {
			return actual instanceof NoSuchFileException ex && "index.csv".equals(ex.getFile());
		}
	}

	@Test
	public void matchesFileName() {
		NoSuchFileException failure= assertThrows(NoSuchFileException.class, () -> {
			throw new NoSuchFileException("index.csv");
		});
		assertThat(failure, new MissingIndex());
	}
}
