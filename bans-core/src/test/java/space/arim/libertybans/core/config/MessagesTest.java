/*
 * LibertyBans
 * Copyright © 2026 Anand Beh
 *
 * LibertyBans is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * LibertyBans is distributed in the hope that it will be useful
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
import org.junit.jupiter.api.io.TempDir;
import space.arim.api.jsonchat.adventure.util.Adventure5Compat;
import space.arim.dazzleconf.ConfigurationOptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MessagesTest {

	@TempDir
	Path folder;

	private MessagesConfig loadDefault(Path langFolder, String langFileOption, ConfigurationOptions options)
			throws IOException {
		Path langFile = langFolder.resolve("messages_" + langFileOption + ".yml");
		ConfigHolder<MessagesConfig> holder = new ConfigHolder<>(MessagesConfig.class, options);
		holder.reload(langFile).join();
		return holder.getConfigData();
	}

	@Test
	void loadScansLangDirectory() throws IOException {
		Path langFolder = folder.resolve("lang");
		Files.createDirectories(langFolder);
		Files.writeString(langFolder.resolve("messages_en.yml"),
				"all:\n  prefix:\n    value: '&aEnglish'\n");
		Files.writeString(langFolder.resolve("messages_fr.yml"),
				"all:\n  prefix:\n    value: '&bFrançais'\n");

		ConfigurationOptions options = new ConfigOptionsProvider(Adventure5Compat.DEFAULT).getOptions();
		MessagesConfig defaultConfig = loadDefault(langFolder, "en", options);
		Messages messages = Messages.load(langFolder, "en", options, defaultConfig);

		assertNotNull(messages.defaultConfig());
		// French locale should resolve to the French config, which differs from English
		MessagesConfig enConfig = messages.forLocale(Locale.ENGLISH);
		MessagesConfig frConfig = messages.forLocale(Locale.FRENCH);
		assertNotEquals(enConfig.all().prefix().value(), frConfig.all().prefix().value());
	}

	@Test
	void forLocaleFallsBackToDefault() throws IOException {
		Path langFolder = folder.resolve("lang");
		Files.createDirectories(langFolder);
		Files.writeString(langFolder.resolve("messages_en.yml"),
				"all:\n  prefix:\n    value: '&aEnglish'\n");

		ConfigurationOptions options = new ConfigOptionsProvider(Adventure5Compat.DEFAULT).getOptions();
		MessagesConfig defaultConfig = loadDefault(langFolder, "en", options);
		Messages messages = Messages.load(langFolder, "en", options, defaultConfig);

		// German is not available; should fall back to the default (English)
		MessagesConfig defaultCfg = messages.defaultConfig();
		MessagesConfig deConfig = messages.forLocale(Locale.GERMAN);
		assertSame(defaultCfg, deConfig);
	}

	@Test
	void forLocaleNullFallsBackToDefault() throws IOException {
		Path langFolder = folder.resolve("lang");
		Files.createDirectories(langFolder);
		Files.writeString(langFolder.resolve("messages_en.yml"),
				"all:\n  prefix:\n    value: '&aEnglish'\n");

		ConfigurationOptions options = new ConfigOptionsProvider(Adventure5Compat.DEFAULT).getOptions();
		MessagesConfig defaultConfig = loadDefault(langFolder, "en", options);
		Messages messages = Messages.load(langFolder, "en", options, defaultConfig);

		assertSame(messages.defaultConfig(), messages.forLocale(null));
	}

	@Test
	void parseLocaleFromFilename() {
		assertEquals(Locale.SIMPLIFIED_CHINESE, Messages.parseLocale("messages_zh_cn.yml"));
		assertEquals(Locale.ENGLISH, Messages.parseLocale("messages_en.yml"));
	}

}
