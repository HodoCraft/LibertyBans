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

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.checkerframework.checker.nullness.qual.Nullable;

/**
 * Resolves a player's locale to an available translation locale.
 * <p>
 * Resolution follows the chain: exact match (language + country) &rarr; language-only
 * match &rarr; the configured default locale (from {@code lang-file}).
 */
public final class LocaleResolver {

	private final Set<Locale> availableLocales;
	private final Locale defaultLocale;
	private final Map<String, Locale> languageToLocale;

	public LocaleResolver(Set<Locale> availableLocales, Locale defaultLocale) {
		this.availableLocales = Set.copyOf(availableLocales);
		this.defaultLocale = defaultLocale;
		Map<String, Locale> langMap = new LinkedHashMap<>();
		for (Locale loc : availableLocales) {
			langMap.putIfAbsent(loc.getLanguage(), loc);
		}
		this.languageToLocale = Map.copyOf(langMap);
	}

	/**
	 * Resolves the given player locale to an available translation locale.
	 *
	 * @param playerLocale the player locale, may be null
	 * @return the resolved locale, never null
	 */
	public Locale resolve(Locale playerLocale) {
		if (playerLocale == null) {
			return defaultLocale;
		}
		playerLocale = normalize(playerLocale);
		if (availableLocales.contains(playerLocale)) {
			return playerLocale;
		}
		Locale languageMatch = languageToLocale.get(playerLocale.getLanguage());
		if (languageMatch != null) {
			return languageMatch;
		}
		return defaultLocale;
	}

	/**
	 * Normalizes a locale to the standard form (lowercase language, uppercase region)
	 * so that locales parsed from filenames and locales reported by platforms compare equal.
	 *
	 * @param locale the locale to normalize
	 * @return the normalized locale
	 */
	public static Locale normalize(Locale locale) {
		return new Locale.Builder()
				.setLanguage(locale.getLanguage())
				.setRegion(locale.getCountry())
				.build();
	}

	/**
	 * Parses a locale from a string such as {@code "en_us"} or {@code "en"} as reported
	 * by certain platforms (e.g. Spigot's {@code Player.getLocale()}).
	 *
	 * @param localeString the locale string, may be null
	 * @return the parsed and normalized locale, or null if the input is null or blank
	 */
	public static @Nullable Locale parseLocaleString(@Nullable String localeString) {
		if (localeString == null || localeString.isBlank()) {
			return null;
		}
		String[] parts = localeString.split("[_\\-]");
		Locale locale = (parts.length >= 2) ? new Locale(parts[0], parts[1]) : new Locale(parts[0]);
		return normalize(locale);
	}

}
