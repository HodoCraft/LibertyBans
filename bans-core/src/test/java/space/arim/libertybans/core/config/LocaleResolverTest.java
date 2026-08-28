/*
 * LibertyBans
 * Copyright © 2026 Anand Beh
 *
 * LibertyBans is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * LibertyBans is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with LibertyBans. If not, see <https://www.gnu.org/licenses/>
 * and navigate to version 3 of the GNU Affero General Public License.
 */

package space.arim.libertybans.core.config;

import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LocaleResolverTest {

	@Test
	void exactMatch() {
		LocaleResolver resolver = new LocaleResolver(Set.of(Locale.ENGLISH, Locale.FRENCH), Locale.ENGLISH);
		assertEquals(Locale.FRENCH, resolver.resolve(Locale.FRENCH));
	}

	@Test
	void languageOnlyFallback() {
		// Available has zh_CN and zh_TW but not zh; player has zh_CN which matches exactly
		LocaleResolver resolver = new LocaleResolver(
				Set.of(Locale.SIMPLIFIED_CHINESE, Locale.TRADITIONAL_CHINESE), Locale.ENGLISH);
		assertEquals(Locale.SIMPLIFIED_CHINESE, resolver.resolve(Locale.SIMPLIFIED_CHINESE));
	}

	@Test
	void languageOnlyFallbackToAvailableLanguage() {
		// Available has only zh_CN; player has zh (language-only). Should fall back to zh_CN.
		LocaleResolver resolver = new LocaleResolver(Set.of(Locale.SIMPLIFIED_CHINESE), Locale.ENGLISH);
		assertEquals(Locale.SIMPLIFIED_CHINESE, resolver.resolve(new Locale("zh")));
	}

	@Test
	void defaultFallback() {
		LocaleResolver resolver = new LocaleResolver(Set.of(Locale.FRENCH), Locale.ENGLISH);
		assertEquals(Locale.ENGLISH, resolver.resolve(Locale.GERMAN));
	}

	@Test
	void nullFallsBackToDefault() {
		LocaleResolver resolver = new LocaleResolver(Set.of(Locale.FRENCH), Locale.ENGLISH);
		assertEquals(Locale.ENGLISH, resolver.resolve(null));
	}

	@Test
	void normalizationMakesLocalesComparable() {
		// Locales parsed from filenames use lowercase country; platforms may report uppercase
		Locale normalized = LocaleResolver.normalize(new Locale("zh", "cn"));
		assertEquals(Locale.SIMPLIFIED_CHINESE, normalized);
	}

	@Test
	void parseLocaleStringSimple() {
		assertEquals(Locale.ENGLISH, LocaleResolver.parseLocaleString("en"));
	}

	@Test
	void parseLocaleStringWithCountry() {
		assertEquals(Locale.SIMPLIFIED_CHINESE, LocaleResolver.parseLocaleString("zh_cn"));
	}

	@Test
	void parseLocaleStringWithHyphen() {
		assertEquals(Locale.US, LocaleResolver.parseLocaleString("en-US"));
	}

	@Test
	void parseLocaleStringNull() {
		assertNull(LocaleResolver.parseLocaleString(null));
	}

	@Test
	void parseLocaleStringBlank() {
		assertNull(LocaleResolver.parseLocaleString("  "));
	}

}
