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

package space.arim.libertybans.env.spigot;

import org.bukkit.entity.Player;

import org.checkerframework.checker.nullness.qual.Nullable;

import java.lang.reflect.Method;

/**
 * Helper to access the player locale on Spigot. The {@code Player.getLocale()} method
 * was added in Spigot 1.12; this helper uses reflection so the module can be compiled
 * against the 1.8.8 API while still supporting per-player locales on newer versions.
 */
final class SpigotLocaleHelper {

	private static final Method GET_LOCALE_METHOD = findGetLocaleMethod();

	private SpigotLocaleHelper() {}

	private static @Nullable Method findGetLocaleMethod() {
		try {
			return Player.class.getMethod("getLocale");
		} catch (NoSuchMethodException ex) {
			return null;
		}
	}

	/**
	 * Gets the locale string from a player, or null if unavailable.
	 *
	 * @param player the player
	 * @return the locale string, or null
	 */
	static @Nullable String getLocaleString(Player player) {
		Method method = GET_LOCALE_METHOD;
		if (method == null) {
			return null;
		}
		try {
			return (String) method.invoke(player);
		} catch (ReflectiveOperationException ex) {
			return null;
		}
	}

}
