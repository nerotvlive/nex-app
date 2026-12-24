/** A die of the Lucide icons: the number of its eyes. */
export interface InstanceDice {
    /** The number of eyes, 1 to 6. */
    eyes: number;
}

/**
 * Rolls a die for an instance that has no icon and no thumbnail: 1 to 6 eyes by chance.
 *
 * @param random gives a number from 0 (included) to 1 (excluded), `Math.random` by default
 * @returns the die
 */
export const rollDice = (random: () => number = Math.random): InstanceDice => ({
    eyes: Math.floor(random() * 6) + 1,
});

/**
 * @param dice a die
 * @returns the Lucide icon class of the die, for example `icon-dice-3`
 */
export const diceClass = (dice: InstanceDice): string => `icon-dice-${dice.eyes}`;
