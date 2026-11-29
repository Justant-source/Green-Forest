import type { ComponentType } from "react";
import type { QuestRunnerProps } from "@/lib/timeroom/questTypes";
import MemoryCards from "./MemoryCards";
import StopWatch from "./StopWatch";
import NumberGrid from "./NumberGrid";
import Territory from "./Territory";
import GoodWords from "./GoodWords";

export const QUEST_COMPONENTS: Record<string, ComponentType<QuestRunnerProps>> = {
  MEMORY_CARDS: MemoryCards,
  STOP_WATCH: StopWatch,
  NUMBER_GRID: NumberGrid,
  TERRITORY: Territory,
  GOOD_WORDS: GoodWords,
};
