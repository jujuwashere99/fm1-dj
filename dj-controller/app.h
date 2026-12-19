/* SPDX-License-Identifier: MPL-2.0 */
#pragma once
#include <stdint.h>
#include "plat.h"

#define APP_NAME "FM-1 DJ"
#define APP_SPLASH_RGB RGB(39, 196, 167)
#define APP_BLOCK 256u
#define APP_USB_ROUTE
#define APP_SYSEX
#define APP_HOST_EXPECT
#define APP_TICK_FAST

enum { OBJ_PANEL, OBJ_BLE, OBJ_NOBJ };
#define APP_STORE_MAP {0xDC000u, 0xDE000u}

void app_init(void);
void app_render(int32_t *lr, uint32_t n, uint32_t master_q12);
void app_panic(void);
void app_ui_init(void);
void app_frame(void);
void app_input_only(void);
void app_tick_fast(void);
void app_say(const char *a, const char *b);
int app_sysex(const uint8_t *p, uint32_t n);
int app_expect(const char *what, int *got);
