// 관리자 화면 표기: 닉네임(실명)
export function nickWithName(nickname?: string | null, name?: string | null): string {
  const n = nickname ?? "";
  return name && name !== n ? `${n}(${name})` : n;
}
