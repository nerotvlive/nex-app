/** A die of the Bootstrap icons: the number of its eyes and whether the filled variant is used. */
export interface InstanceDice {
    /** The number of eyes, 1 to 6. */
    eyes: number;
    /** `true` for the filled icon. */
    filled: boolean;
}

/**
 * Rolls a die for an instance that has no icon and no thumbnail: 1 to 6 eyes, filled or not, each by chance.
 *
 * @param random gives a number from 0 (included) to 1 (excluded), `Math.random` by default
 * @returns the die
 */
export const rollDice = (random: () => number = Math.random): InstanceDice => ({
    eyes: Math.floor(random() * 6) + 1,
    filled: random() < 0.5,
});

/**
 * @param dice a die
 * @returns the Bootstrap icon class of the die, for example `bi-dice-3-fill`
 */
export const diceClass = (dice: InstanceDice): string => `bi-dice-${dice.eyes}${dice.filled ? "-fill" : ""}`;
