#requires -Version 5.1
<#
.SYNOPSIS
    Task 0015 test tool: a stand-in AI server whose chat answer contains the fake test values.

.DESCRIPTION
    A small TcpListener server (no admin rights, no dependency). The chat answer is a findings
    list naming the fake SSN, card number and date of birth, so the AI path carries the values
    through the application exactly as a real model answer would.
    Task 0139: it speaks the OpenAI-compatible format the app uses: POST /v1/chat/completions
    (answer in choices[0].message.content, finish_reason "stop") and GET /v1/models (the model
    ids). The file keeps its old name so the tools and reports that name it still find it.
    Listens on 127.0.0.1 only. Stop it by ending the process.
#>
param(
    [int]$Port = 11499,
    # Task 0139: a neutral name; the product names no model. The caller tells the app the same name.
    [string]$Model = "text-model",
    # Task 0048: how long each chat answer takes (the two-server check keeps Find jobs running long enough to stop a
    # server in the middle of one). 0, the default, answers at once, as before.
    [int]$DelayMs = 0,
    # Task 0064: also a vision model with this name. Its answer names one SSN place (a box, never a value).
    # (Task 0139: the model list states no digest any more, so -VisionDigest is gone.)
    [string]$VisionModel = "",
    [int]$VisionDelayMs = 0
)

$ErrorActionPreference = "Stop"

# The answer content (a JSON string inside the chat-completions envelope). contextText is empty, so the
# application locates each value by its unique place on the page.
$answer = '{"findings":[' +
    '{"pageNumber":1,"entityType":"SSN","matchedText":"412-55-7531","contextText":"","confidence":0.97},' +
    '{"pageNumber":1,"entityType":"CREDIT_CARD_NUMBER","matchedText":"4000 0566 5566 5556","contextText":"","confidence":0.97},' +
    '{"pageNumber":1,"entityType":"DATE_OF_BIRTH","matchedText":"03/14/1962","contextText":"","confidence":0.97}' +
    ']}'
$visionBody = '{"choices":[{"index":0,"message":{"role":"assistant","content":"{@items@:[{@type@:@SSN@,@box@:[480,740,640,780]}]}"},"finish_reason":"stop"}],"usage":{"prompt_tokens":100,"completion_tokens":20}}'.Replace('@', '\"')
$escapedAnswer = $answer.Replace('\', '\\').Replace('"', '\"')
$chatBody = '{"choices":[{"index":0,"message":{"role":"assistant","content":"' + $escapedAnswer + '"},"finish_reason":"stop"}],"usage":{"prompt_tokens":100,"completion_tokens":50}}'

$source = @'
using System;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading;

public sealed class LexaVaultFakeValueOllama
{
    private readonly int port;
    private readonly string model;
    private readonly string chatBody;
    public int DelayMs;
    public string VisionModel = "";
    public string VisionBody = "";
    public int VisionDelayMs;
    private TcpListener listener;

    public LexaVaultFakeValueOllama(int port, string model, string chatBody)
    {
        this.port = port; this.model = model; this.chatBody = chatBody;
    }

    public void Start()
    {
        listener = new TcpListener(IPAddress.Loopback, port);
        listener.Start();
        Thread t = new Thread(AcceptLoop);
        t.IsBackground = true;
        t.Start();
    }

    private void AcceptLoop()
    {
        while (true)
        {
            TcpClient client = listener.AcceptTcpClient();
            ThreadPool.QueueUserWorkItem(Handle, client);
        }
    }

    private void Handle(object state)
    {
        TcpClient client = (TcpClient)state;
        try
        {
            using (client)
            using (NetworkStream stream = client.GetStream())
            {
                string body;
                string path = ReadRequestPath(stream, out body);
                if (path == "/v1/models")
                {
                    Send(stream, 200, "{\"object\":\"list\",\"data\":[{\"id\":\"" + model + "\",\"object\":\"model\"}"
                        + (VisionModel == "" ? "" : ",{\"id\":\"" + VisionModel + "\",\"object\":\"model\"}") + "]}");
                }
                else if (path == "/v1/chat/completions" && VisionModel != "" && body.Contains("\"model\":\"" + VisionModel + "\""))
                {
                    if (VisionDelayMs > 0) Thread.Sleep(VisionDelayMs);
                    Send(stream, 200, VisionBody);
                }
                else if (path == "/v1/chat/completions")
                {
                    if (DelayMs > 0) Thread.Sleep(DelayMs);
                    Send(stream, 200, chatBody);
                }
                else
                {
                    Send(stream, 404, "{}");
                }
            }
        }
        catch { try { client.Close(); } catch { } }
    }

    private static string ReadRequestPath(NetworkStream stream, out string body)
    {
        body = "";
        StreamReader reader = new StreamReader(stream, Encoding.ASCII, false, 4096, true);
        string requestLine = reader.ReadLine();
        if (String.IsNullOrWhiteSpace(requestLine)) return null;
        int contentLength = 0;
        while (true)
        {
            string line = reader.ReadLine();
            if (line == null || line.Length == 0) break;
            if (line.StartsWith("Content-Length:", StringComparison.OrdinalIgnoreCase))
                int.TryParse(line.Substring(15).Trim(), out contentLength);
        }
        char[] buffer = new char[Math.Max(0, contentLength)];
        int offset = 0;
        while (offset < contentLength)
        {
            int read = reader.Read(buffer, offset, contentLength - offset);
            if (read <= 0) break;
            offset += read;
        }
        body = new string(buffer, 0, offset);
        string[] parts = requestLine.Split(' ');
        return parts.Length < 2 ? null : parts[1];
    }

    private static void Send(NetworkStream stream, int status, string body)
    {
        byte[] bodyBytes = Encoding.UTF8.GetBytes(body);
        string headers = "HTTP/1.1 " + status + " X\r\nContent-Type: application/json\r\nContent-Length: "
            + bodyBytes.Length + "\r\nConnection: close\r\n\r\n";
        byte[] headerBytes = Encoding.ASCII.GetBytes(headers);
        stream.Write(headerBytes, 0, headerBytes.Length);
        stream.Write(bodyBytes, 0, bodyBytes.Length);
        stream.Flush();
    }
}
'@

Add-Type -TypeDefinition $source -Language CSharp
$server = New-Object LexaVaultFakeValueOllama($Port, $Model, $chatBody)
$server.DelayMs = $DelayMs
$server.VisionModel = $VisionModel
$server.VisionBody = $visionBody
$server.VisionDelayMs = $VisionDelayMs
$server.Start()
Write-Host "Fake-value stand-in AI server listening on http://127.0.0.1:$Port (model $Model)"
while ($true) { Start-Sleep -Seconds 1 }
