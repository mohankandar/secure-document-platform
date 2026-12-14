/**
 * Task 0035: a mock AI server for the export end-to-end run (task 0139: the connector's format, /v1/...). It finds nothing on any page, so each case finishes without
 * a review and goes straight to its export job. Listens on 127.0.0.1 only; stopped by the returned teardown.
 */
import * as http from 'node:http';
import { E2E_PORTS } from '../e2ePorts';

export default async function globalSetup(): Promise<() => Promise<void>> {
  const port = E2E_PORTS.exportAi;
  const model = 'text-model';
  const chat = JSON.stringify({ choices: [{ message: { content: JSON.stringify({ findings: [] }) }, finish_reason: 'stop' }] });
  const server = http.createServer((req, res) => {
    req.resume();
    req.on('end', () => {
      const url = (req.url || '').split('?')[0];
      const send = (status: number, body: string) => {
        res.writeHead(status, { 'Content-Type': 'application/json', 'Content-Length': Buffer.byteLength(body) });
        res.end(body);
      };
      if (url === '/v1/models') send(200, JSON.stringify({ data: [{ id: model }] }));
      else if (url === '/v1/chat/completions') send(200, chat);
      else send(404, '{}');
    });
  });
  await new Promise<void>((resolve, reject) => { server.once('error', reject); server.listen(port, '127.0.0.1', resolve); });
  return async () => { await new Promise<void>((resolve) => server.close(() => resolve())); };
}
