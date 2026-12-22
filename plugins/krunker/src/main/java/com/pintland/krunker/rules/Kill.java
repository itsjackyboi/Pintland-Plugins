package com.pintland.krunker.rules;

import java.util.UUID;

/**
 * One death. {@code killer} is null when nobody gets the credit.
 *
 * @param weapon the weapon's item id (e.g. "iron_sword"), or null
 * @param melee  true for a hit with the weapon in hand, false for arrows, thrown tridents and falls
 */
public record Kill(UUID victim, UUID killer, String weapon, boolean melee) {}
