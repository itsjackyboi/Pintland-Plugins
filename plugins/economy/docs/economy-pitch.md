# A Macroeconomic Analysis of the Pintland Isles

**Ideas and Discussion Welcome**

> Source of truth for the PintEcon plugin. Text converted from the original pitch PDF (kept privately, not in this repo). Its page 5 also has a "Flow of Currency in Pintland" diagram: players and shops pay into town treasuries, which fund contracts, quests and NPC spending.

## Economy: Player Economy vs. Concept Economy

Big idea: Two economic systems. The Player Economy is how players interact with the world through currency, think item shops and player to player transactions. The so-called "Concept Economy" describes the larger macroeconomic trends which are influenced by the storyline. Aleforge bonds issued by the Liquor Kings for example. The Concept Economy has a direct impact on the Player Economy despite the fact that the players essentially have little to no impact on the Concept Economy.

## Global Currency

- Duckets serve as the global inter-town trade currency, while each town runs its own independent sub-economy.
  - Our biggest concern is inflation, almost everything from here does not allow for the Creation of new Duckets. Strict controls or incentives should be put in place to avoid large farms exchanging one type of item for infinite currency.
- The total supply of Duckets is called M2. We (I) need to track this closely, ideally this will stay flat. Velocity is how much circulation is taking place, I will be tracking this as well.

## The Player Economy

- Player to Player and Player to Shop transactions will be conducted via the EconomyShop Plugin which is already live on the server. The Player Economy must be a closed loop. Duckets move between players and towns, but the system as a whole should never mint money.
  - Supply and Demand dynamically update with each transaction
- The question still remains of how players will generate income. This is really an incentive question, what should we incentivize players to do in the world?
  - Imo, npc questlines, fishing, minigames, casinos, transporting goods, public work building, private building contracts and other labor is preferred over things like mining and farming.
- Each town will have its own preferred method of transacting. These other ways will have a direct exchange rate to the Ducket.
  - Barter system in Shanty Town, certain non farmable items in Providence and Aleforge.
- Every town's make up of shops must be able to buy/sell the full range of normal items. However, certain items may be cheaper or more expensive, more available or more rare depending on trade relations and that town's manufacturing.
  - Providence would likely have much more access to things like high quality armor and weapons for a lower price than the same items in Shanty Town for example.
  - Key to this point is each shop needs to have a finite cash limit which will move as they buy and sell, along with a finite amount of items for sale per day
  - The rate at which these shops restock inventory is a huge factor which I will be tuning through trial and error. This should also be tied to town prosperity, with a bottom floor so one town doesn't go broke forever.
  - If the shop is owned by a player, they will receive all income minus taxes and NPC wages. If the shop is an ambient town shop, all income will go right to that towns treasury
- I propose when you open a shop or buy a ship, you can hire NPCs to be an employee/crew. They can manage your operation while you are gone, but in turn demand a wage. All shop income should come from existing Duckets through player to shop or NPC to shop transactions, never minting new Duckets in the meantime.
- Currency exchanges in each town allow for Duckets to flow freely in the Isles. This will be at set rates that update with story events.
  - I think a strong black market for currencies would be fun, obviously based in Roto.

## Taxes and Treasuries

- One of the biggest pieces of the circulation is taking money out of player pockets and putting it into town treasuries, which then fund different parts of the economy creating the currency loop.
- Taxes should be levied on players for three reasons:
  - First, it can help stop the inflation problem by forcing money out of the system.
  - Second, it can be another very strong incentive driver which can push players towards favorable activity and away from unfavorable activity
  - Third, it will be helpful for simulating governmental activities going forward if we know the town's actual tax revenue.
- I think a small transaction tax should occur on everything through the shops. However, main sources of tax income should eventually come from property taxes, road tolls, docking fees, purchasing luxury goods or rare items and maybe licenses.
  - Income tax is not feasible in mc due to the fact you can shove all your income in a chest in the woods, similarly with a transaction tax, a simple barter system will loop around it.
- Taxes and wages will flow into town treasuries, this will reset how much NPCs from that town can spend each day and how much is available to fund town sponsored contracts.
  - Contracts will likely be available on a random rotating basis with fluctuating rewards based on the size of the town treasury.
- Insider trading and arbitrage will be key areas of the market, I view this as a feature of the economy and in line with this historical period.

## Banks and Insurance

- Banks will be the key intermediary between the player and concept economy. Loans will be available as well as holdings accounts which will earn players small amounts of interest.
  - The tricky part here is paying out interest on holdings without creating new Duckets. Ideally this payment will come from loan income received, but that may take a while to set up.
- Players will need loans to eventually buy land and ships and shops making a credit market feasible
- Insurance companies began as a few people gambling on whether or not ships would return from voyages, as unsexy as insurance is, gambling is smoking hot

## The Concept Economy

- The top down larger picture in the isles. Major story events and intermediary economic news dictates how the global economy runs and directly impacts the player economy. However, these events should almost never spawn in new money.
  - Things like the policies introduced in SOA will have rippling effects on the broader economy going forward.
  - I say "almost" because a new influx of Duckets from an outside economy would be a feasible way to introduce a larger pool of currency
- I believe mercantilism is the appropriate economic theory for the towns to adopt in a story setting. Mercantilism aims for each town to hold as much wealth as possible through a positive balance of trade
  - The main economic levers available are tariffs, monopoly charters, colony income and highly subsidized industries to outcompete rivals in similar markets.
  - This will likely need to be implemented on a concept by concept basis, custom coding the effects into the economy
- The goal is to create an environment in which the macro effects can be felt by the player without them necessarily understanding how it works. As items get scarcer and more expensive, they feel that their town is struggling even if they don't know it's due to embargos on certain goods.
- I aim to develop a bot to simulate broader supply and demand so the concept economy feels alive beyond player activity.
  - This will change the price of basically everything in the world, from items to stock to exchange rates.
  - Programming simple bots with base demand curves will nudge prices with larger story events being the big movers.
- Pitch the idea of performance-based rewards (stock options or currency) that are granted by the gamemaster after concepts. This ties player achievement back into the economy.
  - This will be taken from the town treasury ideally, to avoid infinite money grants after concepts
  - Consistent top performers will gain immense wealth, however this may come at political costs
- As the economy develops, I aim to introduce dynamic stock, bond and forex markets for players and governments to interact with.
- This will be down the road, the markets need base shops and companies to trade on, that will be first priority.

## To Those Drunk in the Back of the Room

- Summary: Duckets chase a limited supply of goods, income is gained through approved incentives, shop income goes to the owner or town, wages and taxes capture that money in town treasuries, those treasuries fund contracts, quests and NPC spending. The storyline moves the dials (tariffs, monopolies, etc), and if M2 is flat and velocity is consistent after six months we're on the right track.

## The Flow of Currency in Pintland

*(Diagram on page 5 of the original PDF, not in this repo.)*

- Build order:
  - Start the economy with a set number of Duckets for each player, ambient shop, casino, spending NPC/bot, certain day one quest lines and town treasuries. Then track total supply (M2) and Velocity
  - Build out income sources (quests, player owned shops, etc)
  - Introduce docking fees and road tolls first, then other forms of moving wealth from players to treasuries
  - Build out ambient shops with limited supplies, dynamic pricing and NPCs with wages
  - Complete the cycle with Towns offering contracts, quests and public building projects
