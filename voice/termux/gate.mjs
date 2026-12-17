// OMP's Bash gate still applies. The normal workbench can edit phone-lab
// without prompting. A transcribed request must not inherit that capability.
export default function voiceGate(api) {
  api.on("tool_call", async (event, ctx) => {
    if (event.toolName === "bash") return;
    const denied = {block:true, reason:"Not authorized from voice. Do not retry."};
    if (event.toolName !== "workbench") return denied;
    const args = event.input || {};
    if (["read","list","device_stats","apps"].includes(args.op) ||
        (!args.op && typeof args.command === "string")) return; // validated by workbench.py
    if (!["write","mkdir","replace","test"].includes(args.op)) return denied;
    const detail = JSON.stringify(args,null,2);
    if (detail.length > 3000 || !ctx.hasUI || !await ctx.ui.confirm("Confirm phone-lab operation",detail))
      return denied;
  });
}
