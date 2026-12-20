import {describe, expect, it} from "vitest";
import {diceClass, rollDice} from "./instanceDice";

describe("instanceDice", () => {
    it("rolls 1 to 6 eyes, filled or not", () => {
        expect(rollDice(() => 0)).toEqual({eyes: 1, filled: true});
        expect(rollDice(() => 0.999)).toEqual({eyes: 6, filled: false});
        expect(diceClass({eyes: 3, filled: true})).toBe("bi-dice-3-fill");
        expect(diceClass({eyes: 5, filled: false})).toBe("bi-dice-5");
    });

    it("uses all faces and both variants over many rolls", () => {
        const classes = new Set<string>();
        for (let i = 0; i < 600; i++) {
            classes.add(diceClass(rollDice()));
        }
        expect(classes.size).toBe(12);
    });
});
