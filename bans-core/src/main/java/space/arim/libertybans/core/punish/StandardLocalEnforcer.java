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

package space.arim.libertybans.core.punish;

import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.inject.Singleton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import space.arim.api.env.annote.PlatformPlayer;
import space.arim.api.jsonchat.adventure.util.ComponentText;
import space.arim.libertybans.api.AddressVictim;
import space.arim.libertybans.api.CompositeVictim;
import space.arim.libertybans.api.NetworkAddress;
import space.arim.libertybans.api.Operator;
import space.arim.libertybans.api.PlayerVictim;
import space.arim.libertybans.api.PunishmentType;
import space.arim.libertybans.api.Victim;
import space.arim.libertybans.api.punish.EnforcementOptions;
import space.arim.libertybans.api.punish.EnforcementOptions.Broadcasting;
import space.arim.libertybans.api.punish.Punishment;
import space.arim.libertybans.api.select.AddressStrictness;
import space.arim.libertybans.api.select.PunishmentSelector;
import space.arim.libertybans.core.config.Configs;
import space.arim.libertybans.core.config.InternalFormatter;
import space.arim.libertybans.core.config.PunishmentAdditionSection;
import space.arim.libertybans.core.config.RemovalsSection;
import space.arim.libertybans.core.database.execute.QueryExecutor;
import space.arim.libertybans.core.database.execute.SQLFunction;
import space.arim.libertybans.core.env.EnvEnforcer;
import space.arim.libertybans.core.env.InstanceType;
import space.arim.libertybans.core.env.Police;
import space.arim.libertybans.core.env.TargetMatcher;
import space.arim.libertybans.core.env.message.KickPlayer;
import space.arim.libertybans.core.punish.permission.PunishmentPermission;
import space.arim.libertybans.core.scope.InternalScopeManager;
import space.arim.libertybans.core.selector.cache.MuteCache;
import space.arim.omnibus.util.ThisClass;
import space.arim.omnibus.util.concurrent.CentralisedFuture;
import space.arim.omnibus.util.concurrent.FactoryOfTheFuture;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static space.arim.libertybans.core.schema.tables.Addresses.ADDRESSES;
import static space.arim.libertybans.core.schema.tables.StrictLinks.STRICT_LINKS;

@Singleton
public final class StandardLocalEnforcer<@PlatformPlayer P> implements LocalEnforcer {

	private final InstanceType instanceType;
	private final Configs configs;
	private final FactoryOfTheFuture futuresFactory;
	private final Provider<QueryExecutor> queryExecutor;
	private final InternalScopeManager scopeManager;
	private final PunishmentSelector selector;
	private final InternalFormatter formatter;
	private final EnvEnforcer<P> envEnforcer;
	private final MuteCache muteCache;

	private static final Logger logger = LoggerFactory.getLogger(ThisClass.get());

	@Inject
	public StandardLocalEnforcer(InstanceType instanceType, Configs configs, FactoryOfTheFuture futuresFactory,
                                 Provider<QueryExecutor> queryExecutor, InternalScopeManager scopeManager, PunishmentSelector selector,
                                 InternalFormatter formatter, EnvEnforcer<P> envEnforcer, MuteCache muteCache) {
		this.instanceType = instanceType;
		this.configs = configs;
		this.futuresFactory = futuresFactory;
		this.queryExecutor = queryExecutor;
        this.scopeManager = scopeManager;
        this.selector = selector;
		this.formatter = formatter;
		this.envEnforcer = envEnforcer;
		this.muteCache = muteCache;
	}

	@Override
	public CentralisedFuture<Void> enforceWithoutSynchronization(Punishment punishment,
																 EnforcementOpts enforcementOptions) {
		assert enforcementOptions.enforcement() != EnforcementOptions.Enforcement.NONE : "Handled elsewhere";

		var arrestsAndNotices = enforceArrestsAndNotices(punishment);
		if (enforcementOptions.broadcasting() == Broadcasting.NONE) {
			return arrestsAndNotices;
		}
		boolean silent = enforcementOptions.broadcasting() == Broadcasting.SILENT;
		String permission = new PunishmentPermission(punishment.getType(), Mode.DO).notifyPermission(silent);
		// Per-locale message production: obtain the layout and format with the locale's config
		// (prefixing is handled by the enforcer)
		Function<Locale, CentralisedFuture<ComponentLike>> messageForLocale = (locale) -> {
			PunishmentAdditionSection section = configs.getMessagesConfig(locale).additions().forType(punishment.getType());
			ComponentText notificationLayout = enforcementOptions.replaceTargetArgument(section.successNotification());
			return formatter.forLocale(locale).formatWithPunishment(notificationLayout, punishment)
					.thenApply((Component component) -> (ComponentLike) component);
		};
		return arrestsAndNotices.thenCompose((ignore) ->
				broadcastToThoseWithPermission(permission, messageForLocale));
	}

	@Override
	public CentralisedFuture<Void> unenforceWithoutSynchronization(Punishment punishment,
																   EnforcementOpts enforcementOptions) {
		assert enforcementOptions.enforcement() != EnforcementOptions.Enforcement.NONE : "Handled elsewhere";

		if (punishment.getType() == PunishmentType.MUTE) {
			muteCache.clearCachedMute(punishment);
		}
		if (enforcementOptions.broadcasting() == Broadcasting.NONE) {
			return completedFuture(null);
		}
		boolean silent = enforcementOptions.broadcasting() == Broadcasting.SILENT;
		Optional<Operator> unOperator = enforcementOptions.unOperator();
		String permission = new PunishmentPermission(punishment.getType(), Mode.UNDO).notifyPermission(silent);
		// Per-locale message production: obtain the layout and format with the locale's config
		// (prefixing is handled by the enforcer)
		Function<Locale, CentralisedFuture<ComponentLike>> messageForLocale = (locale) -> {
			RemovalsSection.PunishmentRemoval section = configs.getMessagesConfig(locale).removals().forType(punishment.getType());
			ComponentText notificationLayout = enforcementOptions.replaceTargetArgument(section.successNotification());
			InternalFormatter localeFormatter = formatter.forLocale(locale);
			if (unOperator.isEmpty()) {
				return localeFormatter.formatNotificationIssue(notificationLayout, punishment, silent)
						.thenApply((Component component) -> (ComponentLike) component);
			}
			return localeFormatter.formatNotificationRevoke(notificationLayout, punishment, unOperator.get(), silent)
					.thenApply((Component component) -> (ComponentLike) component);
		};
		return broadcastToThoseWithPermission(permission, messageForLocale);
	}

	/**
	 * Broadcasts a per-locale message to all players with the given permission.
	 * <p>
	 * When per-player language selection is enabled, recipients are grouped by locale and the
	 * message is formatted once per distinct locale. Otherwise the message is formatted once with
	 * the default (lang-file) configuration, preserving the old behavior.
	 *
	 * @param permission the permission required to receive the message
	 * @param messageForLocale the function producing the complete (prefixed) message for a locale
	 * @return a future completed when all sends are done
	 */
	private CentralisedFuture<Void> broadcastToThoseWithPermission(String permission,
																   Function<Locale, CentralisedFuture<ComponentLike>> messageForLocale) {
		if (!configs.getMainConfig().perPlayerLanguageSelection()) {
			// Legacy behavior: single format with the default configuration, single broadcast
			return messageForLocale.apply(null)
					.thenCompose((notification) -> envEnforcer.sendToThoseWithPermission(permission, notification));
		}
		return envEnforcer.sendToThoseWithPermission(permission, messageForLocale);
	}

	@Override
	public CentralisedFuture<Void> unenforceWithoutSynchronization(long id, PunishmentType type,
																   EnforcementOpts enforcementOptions) {
		assert enforcementOptions.enforcement() != EnforcementOptions.Enforcement.NONE : "Handled elsewhere";

		if (enforcementOptions.broadcasting() != Broadcasting.NONE) {
			// In order to send broadcast messages we need the full punishment details
			// Therefore we need to fetch the punishment, then redirect to the other unenforce method
			logger.trace("Fetching punishment details for id {} and type {}", id, type);
			return selector.getHistoricalPunishmentByIdAndType(id, type).thenCompose((optPunishment) -> {
				if (optPunishment.isEmpty()) {
					// Possible race condition if punishment is expunged
					logger.debug("Tried to unenforce non-existent punishment with id {} and type {}", id, type);
					return completedFuture(null);
				}
				Punishment punishment = optPunishment.get();
				return unenforceWithoutSynchronization(punishment, enforcementOptions);
			}).toCompletableFuture();
		}
		if (type == PunishmentType.MUTE) {
			muteCache.clearCachedMute(id);
		}
		return completedFuture(null);
	}

	@Override
	public CentralisedFuture<Void> clearExpungedWithoutSynchronization(long id) {
		muteCache.clearCachedMute(id);
		return completedFuture(null);
	}

	@Override
	public CentralisedFuture<Void> updateDetailsWithoutSynchronization(Punishment punishment) {
		return ((SecurePunishment) punishment).enforcePunishment(
				punishment.enforcementOptionsBuilder()
						.broadcasting(Broadcasting.NONE)
						.enforcement(EnforcementOptions.Enforcement.SINGLE_SERVER_ONLY)
						.build()
		);
	}

	@Override
	public CentralisedFuture<Void> updateDetailsWithoutSynchronization(long id) {
		return selector.getHistoricalPunishmentById(id).thenCompose((optPunishment) -> {
			if (optPunishment.isEmpty()) {
				// Possible race condition if punishment is expunged
				logger.debug("Tried to update details of non-existent punishment with id {}", id);
				return completedFuture(null);
			}
			return updateDetailsWithoutSynchronization(optPunishment.get());
		}).toCompletableFuture();
	}

	private CentralisedFuture<Void> enforceArrestsAndNotices(Punishment punishment) {

        Predicate<String> serverNameMatch;
        if (instanceType == InstanceType.PROXY) {
            serverNameMatch = scopeManager.deconstruct(punishment.getScope(), (scopeType, scopeValue) -> {
                return switch (scopeType) {
                    case GLOBAL -> (playerServer) -> true;
                    case CATEGORY -> {
                        logger.warn(
                                "You are running LibertyBans on the proxy, but a category-based scope punishment was " +
                                        "issued. This can't be implemented accurately in LibertyBans 1.x, so it might " +
                                        "kick extra players. To fix this, either run LibertyBans on the backend servers," +
                                        "or contribute to the development of LibertyBans 2.x."
                        );
                        yield (playerServer) -> true;
                    }
                    case SERVER -> scopeValue::equals;
                };
            });
        } else if (!scopeManager.scopesApplicableToCurrentServer().contains(punishment.getScope())) {
            return futuresFactory.completedFuture(null);
        } else {
            serverNameMatch = (playerServer) -> true;
        }
		if (!configs.getMainConfig().perPlayerLanguageSelection()) {
			// Legacy behavior: format once with the default configuration, then dispatch
			return formatter.getPunishmentMessage(punishment).thenCompose((message) ->
					dispatchToAffectedPlayers(punishment, serverNameMatch, enforcementCallback(punishment, message)));
		}
		// Per-player behavior: collect affected players, then format and send per player's locale
		return collectAffectedPlayers(punishment, serverNameMatch).thenCompose((players) -> {
			List<CentralisedFuture<Void>> sends = new ArrayList<>(players.size());
			for (P player : players) {
				Locale locale = envEnforcer.localeForPlayer(player);
				InternalFormatter localeFormatter = formatter.forLocale(locale);
				CentralisedFuture<Void> send = localeFormatter.getPunishmentMessage(punishment)
						.thenAcceptSync((message) -> enforceToPlayer(player, punishment, message));
				sends.add(send);
			}
			return (CentralisedFuture<Void>) (CentralisedFuture<?>) futuresFactory.allOf(sends);
		});
	}

	/**
	 * Dispatches the given callback to all players affected by the punishment (legacy single-message path).
	 *
	 * @param punishment the punishment
	 * @param serverNameMatch the server name predicate
	 * @param callback the callback to invoke per affected player
	 * @return a future completed when done
	 */
	private CentralisedFuture<Void> dispatchToAffectedPlayers(Punishment punishment, Predicate<String> serverNameMatch,
															  Consumer<P> callback) {
		Victim victim = punishment.getVictim();
		AddressStrictness strictness = configs.getMainConfig().enforcement().addressStrictness();

		if (victim instanceof PlayerVictim playerVictim) {
			UUID uuid = playerVictim.getUUID();
			if (strictness == AddressStrictness.STRICT) {
				return strict_matchDatabaseUsers(uuid)
						.thenApply(uuids -> {
							if (!uuids.contains(uuid)) {
								// Rare, but possible in case of API shenanigans
								if (!(uuids instanceof HashSet<UUID>)) {
									uuids = new HashSet<>(uuids);
								}
								uuids.add(uuid);
							}
							return new Police<>(new TargetMatcher.UUIDs(uuids), serverNameMatch, callback);
						})
						.thenCompose(envEnforcer::dispatchPolice);
			}
			return envEnforcer.doForPlayerIfOnline(uuid, callback);

		} else if (victim instanceof AddressVictim addressVictim) {
			NetworkAddress address = addressVictim.getAddress();
			return matchAddressPunishment(strictness, address)
					.thenApply(targetMatcher ->
							new Police<>(targetMatcher, serverNameMatch, callback))
					.thenCompose(envEnforcer::dispatchPolice);

		} else if (victim instanceof CompositeVictim compositeVictim) {
			UUID uuid = compositeVictim.getUUID();
			NetworkAddress address = compositeVictim.getAddress();
			return matchAddressPunishment(strictness, address)
					.thenApply(targetMatcher -> {
						if (!targetMatcher.matches(uuid, null)) {
							// Rare condition, but possible in two situations
							// 1) lenient strictness
							// 2) API shenanigans, adding punishments for players never seen before
							targetMatcher = new TargetMatcher.Combined(targetMatcher, new TargetMatcher.UUIDs(Set.of(uuid)));
						}
						return new Police<>(targetMatcher, serverNameMatch, callback);
					})
					.thenCompose(envEnforcer::dispatchPolice);

		} else {
			throw MiscUtil.unknownVictimType(victim.getType());
		}
	}

	/**
	 * Collects the players affected by the punishment without enforcing anything.
	 *
	 * @param punishment the punishment
	 * @param serverNameMatch the server name predicate
	 * @return a future yielding the list of affected players
	 */
	private CentralisedFuture<List<P>> collectAffectedPlayers(Punishment punishment, Predicate<String> serverNameMatch) {
		Victim victim = punishment.getVictim();
		AddressStrictness strictness = configs.getMainConfig().enforcement().addressStrictness();
		List<P> collected = new ArrayList<>();
		Consumer<P> collector = collected::add;

		if (victim instanceof PlayerVictim playerVictim) {
			UUID uuid = playerVictim.getUUID();
			if (strictness == AddressStrictness.STRICT) {
				return strict_matchDatabaseUsers(uuid)
						.thenApply(uuids -> {
							if (!uuids.contains(uuid)) {
								if (!(uuids instanceof HashSet<UUID>)) {
									uuids = new HashSet<>(uuids);
								}
								uuids.add(uuid);
							}
							return new Police<>(new TargetMatcher.UUIDs(uuids), serverNameMatch, collector);
						})
						.thenCompose((police) -> envEnforcer.dispatchPolice(police).thenApply((ignore) -> collected));
			}
			return envEnforcer.doForPlayerIfOnline(uuid, collector).thenApply((ignore) -> collected);

		} else if (victim instanceof AddressVictim addressVictim) {
			NetworkAddress address = addressVictim.getAddress();
			return matchAddressPunishment(strictness, address)
					.thenApply(targetMatcher ->
							new Police<>(targetMatcher, serverNameMatch, collector))
					.thenCompose((police) -> envEnforcer.dispatchPolice(police).thenApply((ignore) -> collected));

		} else if (victim instanceof CompositeVictim compositeVictim) {
			UUID uuid = compositeVictim.getUUID();
			NetworkAddress address = compositeVictim.getAddress();
			return matchAddressPunishment(strictness, address)
					.thenApply(targetMatcher -> {
						if (!targetMatcher.matches(uuid, null)) {
							targetMatcher = new TargetMatcher.Combined(targetMatcher, new TargetMatcher.UUIDs(Set.of(uuid)));
						}
						return new Police<>(targetMatcher, serverNameMatch, collector);
					})
					.thenCompose((police) -> envEnforcer.dispatchPolice(police).thenApply((ignore) -> collected));

		} else {
			throw MiscUtil.unknownVictimType(victim.getType());
		}
	}

	private void enforceToPlayer(P player, Punishment punishment, Component message) {
		switch (punishment.getType()) {
			case BAN, KICK -> {
				if (instanceType == InstanceType.GAME_SERVER
						&& configs.getMainConfig().platforms().gameServers().usePluginMessaging()) {
					// Try to kick by plugin message
					if (envEnforcer.sendPluginMessageIfListening(
							player, new KickPlayer(), new KickPlayer.Data(envEnforcer.getNameFor(player), message)
					)) {
						// Kicked by plugin message
						return;
					}
					// This scenario is a remote possibility if the player joins and is very quickly kicked.
					// That is, the plugin messaging channel is activated a small period after the join event.
					// Using the existing APIs on Bukkit and Sponge, there is no solution to this problem without
					// sacrificing the following important warning message for misconfigured setups.
					logger.warn("Attempted to send plugin message to {}, but it could not be sent.", player);
				}
				envEnforcer.kickPlayer(player, message);
			}
			case MUTE -> {
				/*
				 * Mute enforcement must additionally take into account the mute cache
				 */
				UUID uuid = envEnforcer.getUniqueIdFor(player);
				NetworkAddress address = NetworkAddress.of(envEnforcer.getAddressFor(player));
				muteCache.setCachedMute(uuid, address, punishment);

				envEnforcer.sendMessageNoPrefix(player, message);
			}
			case WARN -> envEnforcer.sendMessageNoPrefix(player, message);
		}
	}

	private Consumer<P> enforcementCallback(Punishment punishment, Component message) {
		return (player) -> enforceToPlayer(player, punishment, message);
	}

	private CentralisedFuture<TargetMatcher> matchAddressPunishment(AddressStrictness strictness,
																	NetworkAddress address) {
		return switch (strictness) {
			// If lenient, we only need to match the address
			case LENIENT -> completedFuture(new TargetMatcher.Address(address));
			// Otherwise, we need to contact the database + find matching players
			case NORMAL, STERN, STRICT -> queryExecutor.get().query(SQLFunction.readOnly(context -> {
				return strictness == AddressStrictness.NORMAL ?
						normal_matchDatabaseUsers(context, address) : stern_strict_matchDatabaseUsers(context, address);
			})).thenApply(uuids -> {
				return new TargetMatcher.Combined(
						// Add the address, in case the user is not recorded yet (cracked network support)
						new TargetMatcher.UUIDs(uuids), new TargetMatcher.Address(address)
				);
			});
		};
	}

	private Set<UUID> normal_matchDatabaseUsers(DSLContext context, NetworkAddress address) {
		return context
                .select(ADDRESSES.UUID)
                .from(ADDRESSES)
                .where(ADDRESSES.ADDRESS.eq(address))
                .fetchSet(ADDRESSES.UUID);
	}

	private Set<UUID> stern_strict_matchDatabaseUsers(DSLContext context, NetworkAddress address) {
		return context
                .select(STRICT_LINKS.UUID2)
                .from(STRICT_LINKS)
                .innerJoin(ADDRESSES)
                .on(STRICT_LINKS.UUID1.eq(ADDRESSES.UUID))
                .where(ADDRESSES.ADDRESS.eq(address))
                .fetchSet(STRICT_LINKS.UUID2);
	}

	private CentralisedFuture<Set<UUID>> strict_matchDatabaseUsers(UUID uuid) {
		return queryExecutor.get().query(SQLFunction.readOnly(context -> context
                .select(STRICT_LINKS.UUID2)
                .from(STRICT_LINKS)
                .where(STRICT_LINKS.UUID1.eq(uuid))
                .fetchSet(STRICT_LINKS.UUID2)));
	}

	private <T> CentralisedFuture<T> completedFuture(T value) {
		return futuresFactory.completedFuture(value);
	}

}
