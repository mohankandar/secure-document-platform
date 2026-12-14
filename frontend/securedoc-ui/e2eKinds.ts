/**
 * Task 0322: the kinds list (task 0317, `GET /business-admin/kinds`) as the mocked API answers it, shortened to the
 * kinds the suites use. Shared by the browser suites that show the Sensitive data card.
 */
const kind = (key: string, name: string, group: string, suggested: boolean, lastFour = false) => ({
  key, name, finds: `${name} values.`, group, suggested, locked: false, whose: 'person',
  styles: lastFour ? ['remove', 'last-four'] : ['remove'], presets: [] as string[],
});

export const KINDS_LIST = {
  listVersion: '2026.12.1',
  kinds: [
    kind('SSN', 'Social Security Number', 'identity', true, true), kind('DATE_OF_BIRTH', 'Date of birth', 'identity', true),
    kind('ITIN', 'ITIN', 'identity', true, true), kind('CREDIT_CARD_NUMBER', 'Credit card number', 'card', true),
    kind('CVV', 'Card security code (CVV)', 'card', true), kind('PIN', 'PIN', 'card', true),
    kind('CREDIT_SCORE', 'Credit score', 'financial', false), kind('EIN', 'EIN', 'financial', false, true),
    kind('PERSON_NAME', 'Person name', 'people', false), kind('SIGNATURE', 'Signature or initials', 'images', false),
  ],
  groups: [{ key: 'identity', name: 'Identity' }, { key: 'card', name: 'Card' }, { key: 'financial', name: 'Financial' },
    { key: 'people', name: 'People' }, { key: 'images', name: 'Images' }],
  presets: [
    { key: 'PCI_DSS', name: 'PCI DSS', covers: 'Payment card data.', notCovered: 'Cardholder names are not found.', kinds: ['CREDIT_CARD_NUMBER', 'CVV', 'PIN'], suggestedKinds: [] as string[] },
    { key: 'GLBA', name: 'GLBA', covers: 'Customers’ financial data.', notCovered: 'Account balances are not found.', kinds: ['SSN', 'ITIN', 'DATE_OF_BIRTH', 'CREDIT_SCORE', 'EIN'], suggestedKinds: ['PERSON_NAME'] },
    { key: 'HIPAA', name: 'HIPAA', covers: 'Health data.', notCovered: 'Diagnoses are not found.', kinds: ['SSN', 'DATE_OF_BIRTH'], suggestedKinds: [] as string[] },
  ],
};
