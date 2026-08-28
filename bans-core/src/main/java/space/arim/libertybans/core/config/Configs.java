/*
 * LibertyBans
 * Copyright © 2023 Anand Beh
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

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import space.arim.libertybans.core.Part;
import space.arim.libertybans.core.importing.ImportConfig;

public interface Configs extends Part {

	MainConfig getMainConfig();

	MessagesConfig getMessagesConfig();

	/**
	 * Returns the message configuration for the given player locale.
	 * <p>
	 * If per-player language selection is disabled, the default (lang-file) configuration
	 * is returned regardless of the given locale.
	 *
	 * @param locale the player locale, may be null
	 * @return the message configuration, never null
	 */
	MessagesConfig getMessagesConfig(Locale locale);
	
	SqlConfig getSqlConfig();

	ImportConfig getImportConfig();

	ScopeConfig getScopeConfig();

	CompletableFuture<Boolean> reloadConfigs();
	
}
