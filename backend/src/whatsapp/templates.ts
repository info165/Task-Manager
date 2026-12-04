export interface TaskAssignmentTemplateParams {
  employeeName: string;
  taskCode: string;
  taskTitle: string;
  taskDescription: string;
  priority: string;
  deadlineFormatted: string;
  instructions: string;
}

export interface TaskReminderTemplateParams {
  employeeName: string;
  taskCode: string;
  taskTitle: string;
  priority: string;
  deadlineFormatted: string;
}

export interface CompletionAckTemplateParams {
  employeeName: string;
  taskCode: string;
  taskTitle: string;
  submittedAtFormatted: string;
}

export interface MetaTemplatePayload {
  messaging_product: "whatsapp";
  recipient_type: "individual";
  to?: string;
  recipient?: string;
  type: "template";
  template: {
    name: string;
    language: { code: string };
    components?: Array<Record<string, unknown>>;
  };
}

export interface MetaInteractiveButtonPayload {
  messaging_product: "whatsapp";
  recipient_type: "individual";
  to?: string;
  recipient?: string;
  type: "interactive";
  interactive: {
    type: "button";
    header?: { type: "text"; text: string };
    body: { text: string };
    footer?: { text: string };
    action: {
      buttons: Array<{
        type: "reply";
        reply: { id: string; title: string };
      }>;
    };
  };
}

export interface MetaTextPayload {
  messaging_product: "whatsapp";
  recipient_type: "individual";
  to?: string;
  recipient?: string;
  type: "text";
  text: { preview_url: false; body: string };
}

export type MetaOutboundPayload =
  | MetaTemplatePayload
  | MetaInteractiveButtonPayload
  | MetaTextPayload;

function sanitizeParam(value: string, maxLen: number): string {
  const singleLine = value.replace(/[\r\n\t]+/g, " ").replace(/\s{2,}/g, " ").trim();
  if (!singleLine) return "N/A";
  return singleLine.slice(0, maxLen);
}

export function buildTaskAssignmentTemplate(
  params: TaskAssignmentTemplateParams,
  languageCode: string
): { payload: MetaTemplatePayload; previewBody: string } {
  const cleanName = sanitizeParam(params.employeeName, 60);
  const cleanCode = sanitizeParam(params.taskCode, 30);
  const cleanTitle = sanitizeParam(params.taskTitle, 100);
  const cleanDesc = sanitizeParam(params.taskDescription, 250);
  const cleanPriority = sanitizeParam(params.priority, 20);
  const cleanDeadline = sanitizeParam(params.deadlineFormatted, 40);
  const cleanInstr = sanitizeParam(params.instructions || "Follow standard SOP.", 200);

  const payload: MetaTemplatePayload = {
    messaging_product: "whatsapp",
    recipient_type: "individual",
    type: "template",
    template: {
      name: "task_assignment",
      language: { code: languageCode },
      components: [
        {
          type: "body",
          parameters: [
            { type: "text", text: cleanName },
            { type: "text", text: cleanCode },
            { type: "text", text: cleanTitle },
            { type: "text", text: cleanDesc },
            { type: "text", text: cleanPriority },
            { type: "text", text: cleanDeadline },
            { type: "text", text: cleanInstr },
          ],
        },
        {
          type: "button",
          sub_type: "quick_reply",
          index: "0",
          parameters: [{ type: "payload", payload: `CMD:ACCEPT:${cleanCode}` }],
        },
        {
          type: "button",
          sub_type: "quick_reply",
          index: "1",
          parameters: [{ type: "payload", payload: `CMD:DECLINE:${cleanCode}` }],
        },
        {
          type: "button",
          sub_type: "quick_reply",
          index: "2",
          parameters: [{ type: "payload", payload: `CMD:START:${cleanCode}` }],
        },
      ],
    },
  };

  const previewBody =
    `Hello ${cleanName}, new task assigned:\n` +
    `Task ID: ${cleanCode}\n` +
    `Title: ${cleanTitle}\n` +
    `Description: ${cleanDesc}\n` +
    `Priority: ${cleanPriority}\n` +
    `Deadline: ${cleanDeadline}\n` +
    `Instructions: ${cleanInstr}\n\n` +
    `Quick buttons: YES | NO | IN PROGRESS\n` +
    `Or reply: ACCEPT ${cleanCode} | DECLINE ${cleanCode} | START ${cleanCode} | DONE ${cleanCode} | BLOCKED ${cleanCode} | HELP ${cleanCode}`;

  return { payload, previewBody };
}

export function buildTaskReminderTemplate(
  templateName: "task_reminder" | "overdue_task",
  params: TaskReminderTemplateParams,
  languageCode: string
): { payload: MetaTemplatePayload; previewBody: string } {
  const cleanName = sanitizeParam(params.employeeName, 60);
  const cleanCode = sanitizeParam(params.taskCode, 30);
  const cleanTitle = sanitizeParam(params.taskTitle, 100);
  const cleanPriority = sanitizeParam(params.priority, 20);
  const cleanDeadline = sanitizeParam(params.deadlineFormatted, 40);

  const payload: MetaTemplatePayload = {
    messaging_product: "whatsapp",
    recipient_type: "individual",
    type: "template",
    template: {
      name: templateName,
      language: { code: languageCode },
      components: [
        {
          type: "body",
          parameters: [
            { type: "text", text: cleanName },
            { type: "text", text: cleanCode },
            { type: "text", text: cleanTitle },
            { type: "text", text: cleanPriority },
            { type: "text", text: cleanDeadline },
          ],
        },
        {
          type: "button",
          sub_type: "quick_reply",
          index: "0",
          parameters: [{ type: "payload", payload: `CMD:START:${cleanCode}` }],
        },
        {
          type: "button",
          sub_type: "quick_reply",
          index: "1",
          parameters: [{ type: "payload", payload: `CMD:DONE:${cleanCode}` }],
        },
      ],
    },
  };

  const label = templateName === "overdue_task" ? "OVERDUE TASK ALERT" : "TASK REMINDER";
  const previewBody =
    `${label} for ${cleanName}:\n` +
    `Task ID: ${cleanCode}\n` +
    `Title: ${cleanTitle}\n` +
    `Priority: ${cleanPriority}\n` +
    `Deadline: ${cleanDeadline}\n\n` +
    `Reply START ${cleanCode}, DONE ${cleanCode}, BLOCKED ${cleanCode}, or HELP ${cleanCode}.`;

  return { payload, previewBody };
}

export function buildCompletionAcknowledgementTemplate(
  params: CompletionAckTemplateParams,
  languageCode: string
): { payload: MetaTemplatePayload; previewBody: string } {
  const cleanName = sanitizeParam(params.employeeName, 60);
  const cleanCode = sanitizeParam(params.taskCode, 30);
  const cleanTitle = sanitizeParam(params.taskTitle, 100);
  const cleanSubmitted = sanitizeParam(params.submittedAtFormatted, 40);

  const payload: MetaTemplatePayload = {
    messaging_product: "whatsapp",
    recipient_type: "individual",
    type: "template",
    template: {
      name: "completion_acknowledgement",
      language: { code: languageCode },
      components: [
        {
          type: "body",
          parameters: [
            { type: "text", text: cleanName },
            { type: "text", text: cleanCode },
            { type: "text", text: cleanTitle },
            { type: "text", text: cleanSubmitted },
          ],
        },
      ],
    },
  };

  const previewBody =
    `Hi ${cleanName}, completion report received for ${cleanCode} (${cleanTitle}) at ${cleanSubmitted}.`;

  return { payload, previewBody };
}

export function buildInWindowTaskActionButtons(
  headerText: string,
  bodyText: string,
  taskCode: string,
  actions: Array<{
    verb: "ACCEPT" | "DECLINE" | "START" | "DONE" | "BLOCKED" | "HELP";
    title: string;
  }>
): MetaInteractiveButtonPayload {
  return {
    messaging_product: "whatsapp",
    recipient_type: "individual",
    type: "interactive",
    interactive: {
      type: "button",
      header: { type: "text", text: headerText.slice(0, 60) },
      body: { text: bodyText.slice(0, 1024) },
      footer: { text: `Or reply: START/DONE/BLOCKED/HELP ${taskCode}`.slice(0, 60) },
      action: {
        buttons: actions.slice(0, 3).map((a) => ({
          type: "reply",
          reply: {
            id: `CMD:${a.verb}:${taskCode}`,
            title: a.title.slice(0, 20),
          },
        })),
      },
    },
  };
}

export function buildHelloWorldTemplate(
  languageCode: string = "en_US"
): { payload: MetaTemplatePayload; previewBody: string } {
  const cleanLang = (languageCode || "en_US").trim() || "en_US";
  const payload: MetaTemplatePayload = {
    messaging_product: "whatsapp",
    recipient_type: "individual",
    type: "template",
    template: {
      name: "hello_world",
      language: { code: cleanLang },
    },
  };
  return {
    payload,
    previewBody: `WhatsApp Cloud API test template (hello_world • ${cleanLang})`,
  };
}

export function buildTextReply(bodyText: string): MetaTextPayload {
  return {
    messaging_product: "whatsapp",
    recipient_type: "individual",
    type: "text",
    text: {
      preview_url: false,
      body: bodyText.slice(0, 4096),
    },
  };
}
