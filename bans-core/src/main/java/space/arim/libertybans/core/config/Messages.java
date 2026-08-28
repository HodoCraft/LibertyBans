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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import space.arim.dazzleconf.ConfigurationOptions;
import space.arim.omnibus.util.ThisClass;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Holds the loaded message configurations for all available locales and resolves
 * per-player locales to the appropriate configuration.
 * <p>
 * The {@link #defaultConfig()} is the configuration matching the configured
 * {@code lang-file}; it is used as the fallback (and for the console). All other
 * locales are loaded by scanning the {@code lang/} directory for {@code messages_*.yml}.
 */
public final class Messages {

	private final MessagesConfig defaultConfig;
	private final Map<Locale, MessagesConfig> configsByLocale;
	private final LocaleResolver localeResolver;

	private static final Logger logger = LoggerFactory.getLogger(ThisClass.get());

	Messages(MessagesConfig defaultConfig, Map<Locale, MessagesConfig> configsByLocale,
			 LocaleResolver localeResolver) {
		this.defaultConfig = defaultConfig;
		this.configsByLocale = configsByLocale;
		this.localeResolver = localeResolver;
	}

	/**
	 * Returns the default message configuration (matching the configured lang-file).
	 *
	 * @return the default config
	 */
	public MessagesConfig defaultConfig() {
		return defaultConfig;
	}

	/**
	 * Returns the message configuration for the given player locale.
	 *
	 * @param playerLocale the player locale, may be null
	 * @return the resolved config, never null
	 */
	public MessagesConfig forLocale(Locale playerLocale) {
		Locale resolved = localeResolver.resolve(playerLocale);
		MessagesConfig config = configsByLocale.get(resolved);
		return config != null ? config : defaultConfig;
	}

	/**
	 * Loads all message configurations from the given lang folder.
	 * <p>
	 * The default configuration is the given {@code defaultConfig} (typically the
	 * lang-file configuration loaded separately for result tracking). All
	 * {@code messages_*.yml} files in the folder are loaded as additional locales.
	 * A corrupt additional translation file is logged and skipped rather than failing
	 * the whole load.
	 *
	 * @param langFolder the lang folder
	 * @param langFileOption the lang-file option value, e.g. "en" or "zh_cn"
	 * @param options the dazzleconf options
	 * @param defaultConfig the pre-loaded default configuration
	 * @return the loaded messages
	 */
	static Messages load(Path langFolder, String langFileOption, ConfigurationOptions options,
						  MessagesConfig defaultConfig) {
		List<Path> langFiles;
		try (var paths = Files.list(langFolder)) {
			langFiles = paths
					.filter(p -> {
						String name = p.getFileName().toString();
						return name.startsWith("messages_") && name.endsWith(".yml");
					})
					.toList();
		} catch (IOException ex) {
			throw new UncheckedIOException("Failed to list language files in " + langFolder, ex);
		}

		Map<Locale, MessagesConfig> configsByLocale = new HashMap<>();
		Locale defaultLocale = parseLocaleOption(langFileOption);
		configsByLocale.put(defaultLocale, defaultConfig);
		for (Path file : langFiles) {
			Locale locale = parseLocale(file.getFileName().toString());
			// The default locale uses the pre-loaded configuration
			if (locale.equals(defaultLocale)) {
				continue;
			}
			ConfigHolder<MessagesConfig> holder = new ConfigHolder<>(MessagesConfig.class, options);
			ConfigResult result = holder.reload(file).join();
			if (result == ConfigResult.SUCCESS_LOADED || result == ConfigResult.SUCCESS_WITH_DEFAULTS) {
				configsByLocale.put(locale, holder.getConfigData());
			} else {
				logger.warn("Failed to load translation file {} (result: {})", file, result);
			}
		}

		LocaleResolver resolver = new LocaleResolver(configsByLocale.keySet(), defaultLocale);
		return new Messages(defaultConfig, configsByLocale, resolver);
	}

	/**
	 * Parses a locale from a lang-file option value such as {@code "en"} or {@code "zh_cn"}.
	 *
	 * @param option the lang-file option value
	 * @return the parsed and normalized locale
	 */
	static Locale parseLocaleOption(String option) {
		String[] parts = option.split("_");
		Locale locale = (parts.length >= 2) ? new Locale(parts[0], parts[1]) : new Locale(parts[0]);
		return LocaleResolver.normalize(locale);
	}

	/**
	 * Parses a locale from a filename such as {@code messages_zh_cn.yml} or {@code messages_de.yml}.
	 *
	 * @param filename the filename
	 * @return the parsed and normalized locale
	 */
	static Locale parseLocale(String filename) {
		String base = filename.substring("messages_".length(), filename.length() - ".yml".length());
		return parseLocaleOption(base);
	}

}
