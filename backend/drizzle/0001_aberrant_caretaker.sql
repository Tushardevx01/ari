CREATE TYPE "public"."file_upload_status" AS ENUM('pending', 'ready', 'failed', 'deleted', 'pending_delete');--> statement-breakpoint
CREATE TABLE "file_objects" (
	"id" uuid PRIMARY KEY DEFAULT gen_random_uuid() NOT NULL,
	"owner_id" text NOT NULL,
	"conversation_id" uuid,
	"message_id" uuid,
	"object_key" text NOT NULL,
	"original_filename" text NOT NULL,
	"mime_type" text NOT NULL,
	"size_bytes" integer NOT NULL,
	"sha256_base64" text,
	"etag" text,
	"status" "file_upload_status" DEFAULT 'pending' NOT NULL,
	"upload_expires_at" timestamp with time zone NOT NULL,
	"uploaded_at" timestamp with time zone,
	"deleted_at" timestamp with time zone,
	"created_at" timestamp with time zone DEFAULT now() NOT NULL,
	"updated_at" timestamp with time zone DEFAULT now() NOT NULL,
	CONSTRAINT "file_objects_object_key_unique" UNIQUE("object_key")
);
--> statement-breakpoint
ALTER TABLE "file_objects" ADD CONSTRAINT "file_objects_conversation_id_conversations_id_fk" FOREIGN KEY ("conversation_id") REFERENCES "public"."conversations"("id") ON DELETE set null ON UPDATE no action;--> statement-breakpoint
ALTER TABLE "file_objects" ADD CONSTRAINT "file_objects_message_id_messages_id_fk" FOREIGN KEY ("message_id") REFERENCES "public"."messages"("id") ON DELETE set null ON UPDATE no action;--> statement-breakpoint
CREATE INDEX "file_objects_owner_created_idx" ON "file_objects" USING btree ("owner_id","created_at");--> statement-breakpoint
CREATE INDEX "file_objects_owner_status_created_idx" ON "file_objects" USING btree ("owner_id","status","created_at");--> statement-breakpoint
CREATE INDEX "file_objects_conversation_idx" ON "file_objects" USING btree ("conversation_id");--> statement-breakpoint
CREATE INDEX "file_objects_message_idx" ON "file_objects" USING btree ("message_id");--> statement-breakpoint
CREATE INDEX "file_objects_status_expires_idx" ON "file_objects" USING btree ("status","upload_expires_at");