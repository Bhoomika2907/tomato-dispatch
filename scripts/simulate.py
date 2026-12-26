#!/usr/bin/env python3
"""Rush hour simulator: 300 orders and 100 riders in 2 minutes, by default.

Restaurants, customers and riders act at the same time over HTTP, like real phones.
Some riders ignore offers, some tap accept twice and some orders are cancelled.
At the end it checks that no order had two riders and no rider had too many orders.

  python3 scripts/simulate.py
  API=https://... SECRET=... python3 scripts/simulate.py --orders 300 --riders 100 --seconds 120
"""
import argparse
import collections
import hashlib
import hmac
import http.client
import json
import os
import random
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from urllib.parse import urlparse

args = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
args.add_argument("--orders", type=int, default=300)
args.add_argument("--riders", type=int, default=100)
args.add_argument("--seconds", type=int, default=120, help="time over which the orders arrive")
args.add_argument("--capacity", type=int, default=2)
args = args.parse_args()

API = urlparse(os.environ.get("API", "http://localhost:8080"))
SECRET = os.environ.get("SECRET", "").strip()
if not SECRET and API.hostname not in ("localhost", "127.0.0.1"):
    sys.exit("STOP  SECRET is empty. The live app needs its own secret, not the one in .env.")
if not SECRET:
    with open(".env") as env:
        SECRET = next((line.split("=", 1)[1].strip() for line in env if line.startswith("PAYMENT_WEBHOOK_SECRET=")), "")

RUN = str(time.time_ns())
# A random empty area in the southern ocean, so other tests do not interfere.
AREA = {"lat": -50 - random.random() * 8, "lng": random.uniform(-150, 150)}

lock = threading.Lock()
connections = threading.local()
last_problem = ""
errors = collections.Counter()
winners = collections.defaultdict(set)   # order id -> riders whose accept succeeded
ready_at, offered_at = {}, {}
delivered, cancelled, ignored = set(), set(), set()
cancelling = set()                       # their slots may already be free on the server
customer_of, restaurant_of = {}, {}
late_accepts = collections.Counter()
over_capacity = 0
finished = threading.Event()


def call(method, path, token=None, body=None, headers=None):
    """One HTTP request. Returns (status, json). Keeps one connection per thread."""
    global last_problem
    data = body if isinstance(body, bytes) else None if body is None else json.dumps(body).encode()
    all_headers = {"Content-Type": "application/json", **(headers or {})}
    if token:
        all_headers["Authorization"] = "Bearer " + token
    for attempt in (1, 2):
        try:
            if getattr(connections, "http", None) is None:
                kind = http.client.HTTPSConnection if API.scheme == "https" else http.client.HTTPConnection
                connections.http = kind(API.netloc, timeout=30)
            connections.http.request(method, path, data, all_headers)
            reply = connections.http.getresponse()
            text = reply.read()
            if reply.status >= 500 or reply.status == 429:
                with lock:
                    errors[f"HTTP {reply.status}"] += 1
            return reply.status, json.loads(text) if text[:1] in (b"{", b"[") else None
        except (OSError, http.client.HTTPException) as problem:
            connections.http = None
            last_problem = f"{type(problem).__name__}: {problem}"
            if attempt == 2:
                with lock:
                    errors[type(problem).__name__] += 1
    return 0, None


def pay(order_id, amount):
    body = json.dumps({"id": f"sim-{order_id}", "type": "payment.succeeded",
                       "data": {"order_id": order_id, "amount": amount}}).encode()
    now = str(int(time.time()))
    signature = hmac.new(SECRET.encode(), now.encode() + b"." + body, hashlib.sha256).hexdigest()
    return call("POST", "/api/payments/webhook", body=body, headers={"X-Signature": f"t={now},v1={signature}"})[0]


def place_order(number):
    time.sleep(max(0, start + number * args.seconds / args.orders - time.time()))
    restaurant = actors["restaurants"][number % len(actors["restaurants"])]
    customer = actors["customers"][number % len(actors["customers"])]
    status, order = call("POST", "/api/orders", customer["token"],
                         {"restaurant_id": restaurant["id"], "items": [{"name": "Dosa", "quantity": 1, "price": 100}]},
                         {"Idempotency-Key": f"sim-{RUN}-{number}"})
    if status not in (200, 201):
        return
    order_id = order["id"]
    customer_of[order_id] = customer["token"]
    restaurant_of[order_id] = restaurant["token"]
    if pay(order_id, 100) != 200:
        return
    for step in ("ACCEPTED", "READY"):
        if step == "READY":
            with lock:
                ready_at[order_id] = time.time()
        if call("POST", f"/api/orders/{order_id}/status", restaurant["token"], {"status": step})[0] != 200:
            with lock:
                ready_at.pop(order_id, None)
            return
    if number % 20 == 0:  # The restaurant cancels 5% of the orders at an awkward moment.
        time.sleep(random.random())
        with lock:
            cancelling.add(order_id)
        if call("POST", f"/api/orders/{order_id}/status", restaurant["token"], {"status": "CANCELLED"})[0] == 200:
            with lock:
                cancelled.add(order_id)


def accept(rider, offer):
    status, reply = call("POST", f"/api/riders/{rider['id']}/offers/{offer['offer_id']}/accept", rider["token"], {})
    with lock:
        if status == 200:
            winners[offer["order_id"]].add(rider["id"])
        elif reply and "error" in reply:
            late_accepts[reply["error"]["code"]] += 1
    return status == 200


def deliver(rider, order_id, carrying):
    time.sleep(random.uniform(1, 4))
    for step in ("PICKED_UP", "DELIVERED"):
        if step == "DELIVERED":
            with lock:
                carrying.discard(order_id)  # before the request, so we never count a slot twice
        status, _ = call("POST", f"/api/orders/{order_id}/status", rider["token"], {"status": step})
        if status != 200:
            with lock:
                carrying.discard(order_id)
            return
        time.sleep(random.uniform(1, 4))
    with lock:
        delivered.add(order_id)


def ride(rider):
    seen, carrying, last_ping = set(), set(), 0
    place = {key: AREA[key] + random.uniform(-0.015, 0.015) for key in AREA}
    time.sleep(random.random() * 2)
    while not finished.is_set():
        if time.time() - last_ping > 5:
            place = {key: place[key] + random.uniform(-0.0005, 0.0005) for key in place}
            call("POST", f"/api/riders/{rider['id']}/location", rider["token"], place)
            last_ping = time.time()
        status, reply = call("GET", f"/api/riders/{rider['id']}/offers", rider["token"])
        for offer in reply["offers"] if status == 200 else []:
            order_id = offer["order_id"]
            with lock:
                offered_at.setdefault(order_id, time.time())
            if offer["offer_id"] in seen:
                continue
            seen.add(offer["offer_id"])
            if order_id not in ignored and random.random() < 0.1:
                with lock:
                    ignored.add(order_id)
                # 10% of orders: the first rider reacts only when time is almost up, or too late.
                threading.Timer(random.uniform(29, 31), accept_and_deliver, (rider, offer, carrying)).start()
            else:
                threading.Thread(target=accept_and_deliver, args=(rider, offer, carrying, True)).start()
        finished.wait(1.5)


def accept_and_deliver(rider, offer, carrying, twice=False):
    global over_capacity
    if twice and random.random() < 0.3:
        threading.Thread(target=accept, args=(rider, offer)).start()  # an impatient double tap
    if accept(rider, offer):
        with lock:
            carrying.add(offer["order_id"])
            if len(carrying - cancelling) > args.capacity:
                over_capacity += 1
        deliver(rider, offer["order_id"], carrying)


def wake_server():
    """Render's free server sleeps when nobody uses it, and needs about a minute to wake."""
    give_up = time.time() + 180
    while call("GET", "/actuator/health")[0] != 200:
        if time.time() > give_up:
            sys.exit(f"STOP  No healthy answer from {API.geturl()} in 3 minutes. {last_problem}")
        print("Waiting for the server to wake up...", flush=True)
        time.sleep(3)
    errors.clear()  # failed tries while it was asleep are not server errors


wake_server()
status, actors = call("POST", "/api/eval/actors", body={
    "riders": args.riders, "restaurants": 20, "customers": 50, "rider_capacity": args.capacity, "near": AREA})
if status not in (200, 201):
    sys.exit(f"STOP  Could not create actors at {API.geturl()} (HTTP {status}). {last_problem}")

probe = json.dumps({"id": "probe-" + RUN, "type": "test.probe"}).encode()
now = str(int(time.time()))
signature = hmac.new(SECRET.encode(), now.encode() + b"." + probe, hashlib.sha256).hexdigest()
if call("POST", "/api/payments/webhook", body=probe, headers={"X-Signature": f"t={now},v1={signature}"})[0] != 200:
    sys.exit(f"STOP  Payment signature refused. The secret you gave has {len(SECRET)} characters. "
             "Compare that with PAYMENT_WEBHOOK_SECRET on the server.")

print(f"{args.orders} orders, {args.riders} riders, {args.seconds} seconds, at {API.geturl()}")
start = time.time()
riders = [threading.Thread(target=ride, args=(rider,), daemon=True) for rider in actors["riders"]]
for thread in riders:
    thread.start()
with ThreadPoolExecutor(30) as pool:
    list(pool.map(place_order, range(args.orders)))
print(f"All orders sent after {time.time() - start:.0f} s. Waiting for the last deliveries...")

deadline = time.time() + 100  # enough for three expired offers in a row
while time.time() < deadline:
    with lock:
        open_orders = set(ready_at) - delivered - cancelled
    if not open_orders:
        break
    time.sleep(1)
finished.set()
for thread in riders:
    thread.join(10)

# Ask the server who has each order, and compare with what the riders were told.
def disagrees(order_id):
    status, order = call("GET", f"/api/orders/{order_id}", customer_of[order_id])
    return status != 200 or order["rider_id"] not in winners[order_id]


# Slow requests may still be running and changing these, so take a copy under the lock.
with lock:
    accepted = list(winners)
    waits = sorted(offered_at[order_id] - ready_at[order_id] for order_id in offered_at if order_id in ready_at)
    unfinished = set(ready_at) - delivered - cancelled
with ThreadPoolExecutor(10) as pool:
    wrong_rider = sum(pool.map(disagrees, accepted))
with lock:
    two_riders = [order_id for order_id, who in winners.items() if len(who) > 1]
# Leave nothing behind for the server to keep working on. Orders already picked up stay as they are.
with ThreadPoolExecutor(10) as pool:
    list(pool.map(lambda order_id: call("POST", f"/api/orders/{order_id}/status", restaurant_of[order_id],
                                        {"status": "CANCELLED"}), unfinished))

print(f"""
Orders made READY          {len(ready_at)} of {args.orders}
Delivered                  {len(delivered)}
Cancelled                  {len(cancelled)}
Not finished               {len(unfinished)}
First rider was slow       {len(ignored)}
Accepts refused            {dict(late_accepts) or 0}
Server errors              {dict(errors) or 0}""")
if waits:
    print(f"READY until a rider saw it median {waits[len(waits) // 2]:.1f} s, "
          f"95% within {waits[int(len(waits) * 0.95)]:.1f} s, slowest {waits[-1]:.1f} s (riders look every 1.5 s)")
print()
passed = True
for name, bad in (("orders with two riders", len(two_riders)), ("riders over capacity", over_capacity),
                  ("orders where the server names another rider", wrong_rider),
                  ("orders never finished", len(unfinished)),
                  ("orders that failed before READY", args.orders - len(ready_at))):
    print(f"{'PASS' if bad == 0 else 'FAIL'}  {name}: {bad}")
    passed = passed and bad == 0
sys.exit(0 if passed else 1)
