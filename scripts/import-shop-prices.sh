#!/usr/bin/env bash
# Imports a balanced price list into the EconomyMod server shops (/servershop).
#
# Sell prices are the median of four public price lists (December 2026):
#   - EssentialsX default worth.yml            github.com/EssentialsX/Essentials
#   - queengooborg balanced worth.yml (26.3)   gist.github.com/queengooborg/92d08120f0d6d25175f6c7a30e3ccac7
#   - Roukaysa worth.yml (X00LA base)          gist.github.com/Roukaysa/b1b8f06763b593c5b3db12e5d9b01882
#   - finndo77 mc-worth                        github.com/finndo77/mc-worth
# Outliers (>5x the other sources) were dropped; with two disagreeing sources the
# queengooborg value (maintained for 26.3) was kept. Storage blocks are exactly 9x their item,
# so nothing can be bought, crafted and sold back for a profit.
# Buy price = sell price x BUY_MULT (GUI shop configs use 2x-4x; default 3).
#
# The import is idempotent: running it again updates the prices instead of duplicating items.
#
# Usage:
#   ./import-shop-prices.sh rcon            # via RCON with mcrcon (default)
#   ./import-shop-prices.sh screen <name>   # types the commands into a screen session
#   ./import-shop-prices.sh tmux <target>   # types the commands into a tmux session/pane
#   ./import-shop-prices.sh print           # only prints the commands
#
# Environment: BUY_MULT (3), SERVER_DIR (.) to read rcon.port / rcon.password from server.properties,
#              RCON_HOST (127.0.0.1), RCON_PORT, RCON_PASS.
set -euo pipefail

MODE="${1:-rcon}"
TARGET="${2:-minecraft}"
BUY_MULT="${BUY_MULT:-3}"

# shop id | display name | icon
SHOPS='
ores|Ores and Minerals|minecraft:diamond
blocks|Building Blocks|minecraft:bricks
farming|Farming and Food|minecraft:wheat
mobs|Mob Drops|minecraft:bone
'

# shop | item | sell price per single item
PRICES='
ores|coal|9
ores|raw_copper|10
ores|copper_ingot|11
ores|raw_iron|15
ores|iron_ingot|18
ores|raw_gold|56
ores|gold_ingot|60
ores|redstone|14
ores|lapis_lazuli|13
ores|quartz|14
ores|amethyst_shard|9
ores|glowstone_dust|9
ores|emerald|55
ores|diamond|400
ores|ancient_debris|970
ores|netherite_scrap|1200
ores|netherite_ingot|5000
ores|coal_block|81
ores|iron_block|162
ores|gold_block|540
ores|redstone_block|126
ores|lapis_block|117
ores|emerald_block|495
ores|diamond_block|3600
ores|quartz_block|56
blocks|cobblestone|1
blocks|stone|2.5
blocks|cobbled_deepslate|1.3
blocks|dirt|0.75
blocks|sand|0.75
blocks|gravel|0.75
blocks|flint|0.55
blocks|glass|2.25
blocks|sandstone|2.5
blocks|oak_log|8
blocks|spruce_log|8
blocks|birch_log|8
blocks|jungle_log|8
blocks|acacia_log|8
blocks|dark_oak_log|8
blocks|mangrove_log|8
blocks|cherry_log|8
blocks|oak_planks|2
blocks|obsidian|75
blocks|netherrack|1
blocks|end_stone|15
blocks|ice|5
blocks|snow_block|4
blocks|clay_ball|3
blocks|terracotta|10
blocks|bricks|19
blocks|prismarine_shard|5.5
farming|wheat|3
farming|bread|10
farming|carrot|0.8
farming|potato|0.55
farming|baked_potato|1.7
farming|beetroot|0.65
farming|melon_slice|3
farming|pumpkin|18
farming|sugar_cane|1
farming|cactus|4.5
farming|bamboo|0.8
farming|cocoa_beans|4
farming|apple|6.5
farming|egg|0.75
farming|sweet_berries|3.3
farming|kelp|2.5
farming|nether_wart|8
farming|honey_bottle|4.25
farming|cooked_beef|7
farming|cooked_porkchop|5.5
farming|cooked_chicken|4
farming|cooked_mutton|2.3
farming|golden_carrot|49
mobs|rotten_flesh|0.5
mobs|bone|2
mobs|string|1.5
mobs|spider_eye|3.3
mobs|gunpowder|11
mobs|ender_pearl|32
mobs|blaze_rod|25
mobs|ender_eye|44.5
mobs|slime_ball|13
mobs|leather|7.5
mobs|feather|1.8
mobs|arrow|1
mobs|ghast_tear|82.5
mobs|magma_cream|24
mobs|ink_sac|3
mobs|phantom_membrane|1.4
mobs|shulker_shell|34
mobs|rabbit_hide|1.3
'

# Prints every console command (no leading slash).
commands() {
	echo "$SHOPS" | while IFS='|' read -r id name icon; do
		[ -z "$id" ] && continue
		echo "servershop create $id $name"
		echo "servershop icon $id $icon"
	done
	# Lot size: 64 items under 1, 16 items under 5, otherwise 1 item. Prices are per lot.
	echo "$PRICES" | awk -F'|' -v mult="$BUY_MULT" 'NF == 3 {
		unit = $3 + 0
		lot = unit < 1 ? 64 : (unit < 5 ? 16 : 1)
		printf "servershop set %s minecraft:%s %d %.2f %.2f\n", $1, $2, lot, unit * lot * mult, unit * lot
	}'
}

prop() { # reads a key from server.properties
	local file="${SERVER_DIR:-.}/server.properties"
	[ -f "$file" ] && grep -E "^$1=" "$file" | head -1 | cut -d= -f2- | tr -d '\r' || true
}

case "$MODE" in
	print)
		commands
		;;
	rcon)
		command -v mcrcon >/dev/null || { echo "mcrcon not found: install it (https://github.com/Tiiffi/mcrcon) or use 'screen'/'tmux' mode." >&2; exit 1; }
		export MCRCON_HOST="${RCON_HOST:-127.0.0.1}"
		export MCRCON_PORT="${RCON_PORT:-$(prop rcon.port)}"; MCRCON_PORT="${MCRCON_PORT:-25575}"
		export MCRCON_PASS="${RCON_PASS:-$(prop rcon.password)}"
		[ -n "$MCRCON_PASS" ] || { echo "No RCON password: set RCON_PASS or SERVER_DIR (enable-rcon=true in server.properties)." >&2; exit 1; }
		commands | xargs -d '\n' mcrcon -c
		;;
	screen)
		commands | while IFS= read -r c; do screen -S "$TARGET" -p 0 -X stuff "$c"$'\r'; sleep 0.1; done
		echo "Commands sent to screen session '$TARGET'. Check the server console for the results."
		;;
	tmux)
		commands | while IFS= read -r c; do tmux send-keys -t "$TARGET" "$c" Enter; sleep 0.1; done
		echo "Commands sent to tmux target '$TARGET'. Check the server console for the results."
		;;
	*)
		echo "Usage: $0 [rcon|screen <session>|tmux <target>|print]" >&2
		exit 2
		;;
esac
