# Meta WhatsApp Business Platform Setup & Approved Templates

## 1. Webhook Configuration (Meta App Dashboard)

1. In [Meta for Developers](https://developers.facebook.com/), open your app -> **WhatsApp -> Configuration -> Webhook**.
2. Set **Callback URL** to:
   `https://<your-cloud-run-url>/webhooks/whatsapp`
3. Set **Verify Token** to the exact value stored in Secret Manager (`meta-webhook-verify-token`).
4. Click **Verify and Save**.
5. Under **Webhook fields**, subscribe to **`messages`**.

---

## 2. Required Meta-Approved Message Templates

Create and submit these four **Utility** templates in **Meta WhatsApp Manager** under language `en_US`. Always keep the Task ID (`{{2}}`) visible so employees can reply with text commands even if quick-reply buttons are unavailable.

### Template 1: `task_assignment`
- **Category:** `UTILITY`
- **Body:**
  ```text
  Hello {{1}}, a new task has been assigned to you in Funscholar Task Manager.

  Task ID: {{2}}
  Title: {{3}}
  Details: {{4}}
  Priority: {{5}}
  Deadline: {{6}}
  Instructions: {{7}}

  Reply with:
  ACCEPT {{2}} | START {{2}} | DONE {{2}} | BLOCKED {{2}} | HELP {{2}}
  ```
- **Quick Reply Buttons:**
  1. `Accept Task` (Dynamic payload bound at send time: `CMD:ACCEPT:<TASK_CODE>`)
  2. `Need Help` (Dynamic payload bound at send time: `CMD:HELP:<TASK_CODE>`)

### Template 2: `task_reminder`
- **Category:** `UTILITY`
- **Body:**
  ```text
  Reminder for {{1}}: Please check your Funscholar task.

  Task ID: {{2}}
  Title: {{3}}
  Priority: {{4}}
  Deadline: {{5}}

  Reply START {{2}}, DONE {{2}}, BLOCKED {{2}}, or HELP {{2}}.
  ```
- **Quick Reply Buttons:**
  1. `Start Work` (`CMD:START:<TASK_CODE>`)
  2. `Mark Done` (`CMD:DONE:<TASK_CODE>`)

### Template 3: `overdue_task`
- **Category:** `UTILITY`
- **Body:**
  ```text
  OVERDUE ALERT for {{1}}: Task {{2}} has passed its deadline.

  Title: {{3}}
  Priority: {{4}}
  Deadline was: {{5}}

  Please reply immediately with START {{2}}, DONE {{2}} [remarks], or BLOCKED {{2}} [reason].
  ```
- **Quick Reply Buttons:**
  1. `Start Work` (`CMD:START:<TASK_CODE>`)
  2. `Mark Done` (`CMD:DONE:<TASK_CODE>`)

### Template 4: `completion_acknowledgement`
- **Category:** `UTILITY`
- **Body:**
  ```text
  Thank you {{1}}. Your completion report for task {{2}} ({{3}}) was received on {{4}}.

  It is now awaiting review and approval from your reporting manager.
  ```

---

## 3. 24-Hour Customer Service Window Behavior

- Whenever an employee replies via WhatsApp, the backend records `users/{uid}.lastWhatsappInboundAt`.
- **Outside 24 hours (or first contact):** The backend sends one of the Meta-approved `UTILITY` templates above.
- **Inside 24 hours:** Interactive quick-reply action menus and free-form confirmation/clarification replies are permitted without template fees, and quick-reply button IDs (`CMD:<VERB>:<TASK_CODE>`) are paired with text-command instructions as fallback.
