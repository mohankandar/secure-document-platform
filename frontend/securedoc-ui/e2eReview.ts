/**
 * Task 0186: the Review answers of the mocked API, built from a suite's list of review items, the way the server answers:
 * `GET /review-cases` lists the cases in the items' order with their counts (one page; the suites have fewer than 50),
 * and `GET /review-items?packageId=` answers that case's items only. Shared by the browser suites.
 */
interface MockItem {
  packageId: string;
}

/** The page of cases in Review: one per case of the items, in their order, plus the cases whose field check waits. */
export function reviewCasesOf(items: readonly MockItem[], heldFieldChecks: readonly string[] = [], urgent: readonly string[] = []) {
  const order: string[] = [];
  for (const item of items) if (!order.includes(item.packageId)) order.push(item.packageId);
  for (const id of heldFieldChecks) if (!order.includes(id)) order.push(id);
  const cases = order.map((packageId) => ({
    packageId,
    priority: urgent.includes(packageId) ? 'URGENT' : 'NORMAL',
    openFindings: items.filter((i) => i.packageId === packageId).length,
    fieldCheckHeld: heldFieldChecks.includes(packageId),
  }));
  return { cases, totalCases: cases.length, totalFindings: items.length, totalFieldChecks: heldFieldChecks.length, next: null };
}

/** The review items the request asks for: one case's with `packageId`, else all of them. */
export function reviewItemsFor<T extends MockItem>(url: URL, items: readonly T[], autoRedactThreshold = 0.85) {
  const packageId = url.searchParams.get('packageId');
  const chosen = packageId ? items.filter((i) => i.packageId === packageId) : [...items];
  return { totalItems: chosen.length, items: chosen, autoRedactThreshold };
}
