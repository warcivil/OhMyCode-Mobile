// Test-only Node preload. No requests are forwarded to a public service.
let registered = false
let order = []
const device = "a".repeat(43)
const key = "sk-lama-" + "mockMobile"
globalThis.fetch = async (input, init) => {
  const request = new Request(input, init)
  const { origin, pathname } = new URL(request.url)
  if (origin !== "https://ohmylama.ru") return new Response(null, {status: 404})
  if (pathname === "/api/desktop-auth/start") {
    const data = await request.json()
    registered = Boolean(data.public_key)
    if (!registered) return new Response(null, {status: 400})
    return Response.json({
      device_code: device,
      verification_uri: origin + "/desktop/connect#code=" + device,
      user_code: "00ABCD",
      expires_in: 60,
    })
  }
  if (pathname === "/api/desktop-auth/token" && registered && (await request.json()).device_code === device) {
    return Response.json({ api_key: key, device_bound: true })
  }
  if (request.headers.get("authorization") !== "Bearer " + key) return new Response(null, {status: 401})
  if (!request.headers.get("x-ohmycode-signature")) return new Response(null, {status: 403})
  if (pathname === "/v1/chat/completions") {
    return reply(await request.json())
  }
  if (pathname === "/v1/account") {
    return Response.json({balance: "42.35", currency: "RUB", desktop_routes: {"gpt-6.2-sol": order}})
  }
  if (pathname === "/v1/account/routes/gpt-6.2-sol" && request.method === "PUT") {
    const body = await request.json()
    if (!Array.isArray(body.order) || body.order.includes("r99")) return new Response(null, {status: 400})
    order = body.order
    return Response.json({saved: true})
  }
  return new Response(null, {status: 404})
}

// Exercise the real session tool loop without calling a model or charging an account.
function reply(request) {
  const available = new Set((request.tools ?? []).map(t => t.function?.name))
  const messages = request.messages ?? []
  const outputs = messages.filter(message => message.role === "tool").map(message => String(message.content))
  let text = "Local test"
  let call
  if (available.size && messages.some(m => m.role === "user" && JSON.stringify(m.content).includes("Inspect demo.txt"))) {
    if (request.model !== "kimi-k3" || !available.has("read") || !available.has("edit")) {
      text = "fixture: incorrect model or missing tools"
    } else if (outputs.length === 0) {
      call = ["read", {path: "demo.txt"}]
    } else if (outputs.length === 1 && outputs[0].includes("mobile-ready")) {
      call = ["edit", {path: "demo.txt", oldString: "mobile-ready", newString: "mobile-tested"}]
    } else if (outputs.length === 2) {
      call = ["read", {path: "demo.txt"}]
    } else {
      text = outputs.length === 3 && outputs[2].includes("mobile-tested") ? "Mobile edit verified" : "fixture: unexpected tool result"
    }
  }
  if (available.has("shell") && messages.some(m => m.role === "user" && JSON.stringify(m.content).includes("echo hello-from-shell"))) {
    if (!outputs.length) call = ["shell", {command:"echo hello-from-shell"}]
    else text = outputs[0].includes("hello-from-shell") ? "hello-from-shell" : "fixture: shell output missing"
  }
  if (available.has("shell") && messages.some(m => m.role === "user" && JSON.stringify(m.content).includes("touch denied.txt"))) {
    if (!outputs.length) call = ["shell", {command:"touch denied.txt"}]
    else text = "Permission decision received"
  }
  const fields = call
    ? {tool_calls: [{index: 0, id: "call_" + outputs.length, type: "function",
        function: {name: call[0], arguments: JSON.stringify(call[1])}}]}
    : {content: text}
  const reason = call ? "tool_calls" : "stop"
  const base = {id: "chatcmpl-" + Date.now(), model: request.model, created: Math.floor(Date.now()/1000)}
  if (!request.stream) return Response.json({...base, object: "chat.completion", choices: [
    {index: 0, message: {role:"assistant", ...fields}, finish_reason: reason},
  ]})
  const frames = [{role:"assistant"}, fields, {}].map((delta, i) =>
    "data: " + JSON.stringify({...base, object:"chat.completion.chunk", choices:[
      {index:0, delta, finish_reason: i === 2 ? reason : null},
    ]}) + "\n\n")
  frames.push("data: " + JSON.stringify({...base, object:"chat.completion.chunk", choices:[],
    usage:{prompt_tokens:130,completion_tokens:10,total_tokens:140}}) + "\n\n")
  return new Response(frames.join("") + "data: [DONE]\n\n", {headers: {"content-type": "text/event-stream"}})
}
