import {describe, expect, it} from "vitest";
import {diceClass, rollDice} from "./instanceDice";

describe("instanceDice", () => {
    it("rolls 1 to 6 eyes", () => {
        expect(rollDice(() => 0)).toEqual({eyes: 1});
        expect(rollDice(() => 0.999)).toEqual({eyes: 6});
        expect(diceClass({eyes: 3})).toBe("icon-dice-3");
        expect(diceClass({eyes: 5})).toBe("icon-dice-5");
    });

    it("uses all faces over many rolls", () => {
        const classes = new Set<string>();
        for (let i = 0; i < 600; i++) {
            classes.add(diceClass(rollDice()));
        }
        expect(classes.size).toBe(6);
    });
});
