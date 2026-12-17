package cp.player.core.lyrics

/**
 * 常用英文歌词与高频词的「音节数 · 音节重读位置 · 词尾辅音收势」速查表。
 *
 * ## 为什么需要它
 * 1. 仅靠手写 130 个词会导致未命中词默认「首音节 1.0、其余 0.72」——像 `forever`、`together`、
 *    `remember`、`without` 等次重读在第二音节的词全部分错；
 * 2. 仅靠拼写末字母判断收势会把 `love`、`breathe` 误判为开音节（末字母 `e` 不发音）。
 *
 * ## 编码
 * [PACKED] 每 3 个 Base64 字符（18 bit）对应一个词条：
 * - `bits 0..2`：音节数 `1..7`
 * - `bits 3..4`：词尾收势类 `0=元音(0ms) · 1=鼻/流音(15ms) · 2=浊阻音(30ms) · 3=清阻音(45ms)`
 * - `bits 5..16`：前 6 个音节各自重读等级（每音节 2 bit：`0=非重读 · 1=主重读 · 2=次重读`）
 *
 * ## 数据来源
 * - CMU Pronouncing Dictionary (`cmusphinx/cmudict`, BSD-2-Clause)
 * - Google 10000 English (`first20hours/google-10000-english`, MIT)
 * 共收录 6500 词。**由 `scripts/gen_english_lexicon.py` 生成，勿手改。**
 */
internal object EnglishLexiconTable {

    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"

    private val WORD_CHUNKS = arrayOf(
        "a|aaa|aaron|ab|abc|ability|able|abortion|about|above|abroad|absence|absolute|absolutely|abstract|abuse|ac|acad" +
            "emic|academy|acc|accept|acceptable|acceptance|accepted|access|accessibility|accessible|accessories|accessory|a" +
            "ccident|accidents|accommodation|accommodations|accordance|according|accordingly|account|accountability|account" +
            "ing|accounts|accredited|accuracy|accurate|ace|achieve|achieved|achievement|acid|acoustic|acquired|acquisition|" +
            "acres|acrobat|across|act|acting|action|actions|activation|active|activities|activity|actor|actors|acts|actual|" +
            "actually|acute|ad|adam|adams|adapter|adapters|add|added|addiction|adding|addition|additional|additions|address" +
            "|addressed|addresses|addressing|adds|adequate|adjacent|adjust|adjustable|adjusted|adjustment|admin|administrat" +
            "ion|administrative|administrator|administrators|admission|admissions|adobe|adopt|adopted|adoption|ads|adult|ad" +
            "ults|advance|advanced|advances|advantage|advantages|adventure|adventures|adverse|advertise|advertisement|adver" +
            "tiser|advertisers|advertising|advice|advised|advisor|advisory|advocacy|ae|affairs|affect|affected|affiliate|af" +
            "filiated|affiliates|afford|affordable|afghanistan|afraid|africa|african|after|afternoon|ag|again|against|age|a" +
            "ged|agencies|agency|agenda|agent|agents|ages|aging|ago|agree|agreed|agreement|agreements|agricultural|agricult" +
            "ure|ah|ahead|ahh|ai|aid|aids|aim|aimed|aims|aint|air|aircraft|airline|airlines|airport|aka|al|alabama|alan|ala" +
            "rm|alaska|albany|albert|alberta|album|albums|alcohol|alert|alerts|alex|alexander|algorithm|algorithms|ali|alic" +
            "e|alien|alive|all|allen|alliance|allocated|allocation|allow|allowed|allowing|allows|almost|alone|along|alpha|a" +
            "lphabetical|already|also|alt|alternate|alternative|alternatives|although|aluminum|alumni|always|am|amateur|ama" +
            "zing|amazon|amber|amd|amended|amendment|amendments|amenities|america|american|americans|among|amount|amounts|a" +
            "mp|amsterdam|amy|an|anal|analog|analyses|analysis|analyst|ancient|and|anderson|andrew|andy|angel|angeles|angel" +
            "s|angle|angry|animal|animals|animated|animation|anime|ann|anna|anne|anniversary|annotation|announce|announced|" +
            "announcement|announcements|announces|annual|annually|anonymous|another|answer|answered|answers|antenna|anthony" +
            "|anti|antique|antiques|antivirus|antonio|anxiety|any|anybody|anymore|anyone|anything|anytime|anyway|anywhere|a" +
            "ol|ap|apache|apart|apartment|apartments|api|app|apparel|apparent|apparently|appeal|appeals|appear|appearance|a" +
            "ppeared|appearing|appears|appendix|apple|appliance|appliances|applicable|applicant|applicants|application|appl" +
            "ications|applied|applies|apply|applying|appointed|appointment|appreciate|approach|approaches|appropriate|appro" +
            "val|approve|approved|approximately|april|ar|arab|arabia|arabic|arc|arcade|arch|architect|architectural|archite" +
            "cture|archive|archived|archives|are|area|areas|arena|arent|argentina|argument|arguments|arising|arizona|arkans" +
            "as|arm|armed|arms|army|around|arranged|arrangement|arrangements|array|arrested|arrival|arrive|arrived|arrow|ar" +
            "t|arthur|article|articles|artificial|artist|artists|arts|artwork|as|ash|asia|asian|aside|ask|asked|asking|asle" +
            "ep|asp|aspect|aspects|ass|assault|assembly|assess|assessed|assessment|assessments|asset|assets|assigned|assign" +
            "ment|assignments|assist|assistance|assistant|assisted|associate|associated|associates|association|associations" +
            "|assume|assumed|assumes|assurance|astronomy|at|athens|athletic|athletics|atlanta|atlantic|atlas|atm|atmosphere" +
            "|atom|atomic|attach|attached|attachment|attachments|attack|attacks|attempt|attempts|attend|attendance|attended" +
            "|attending|attention|attitude|attorney|attorneys|attraction|attractions|attractive|attribute|attributes|au|auc" +
            "tion|auctions|aud|audience|audio|audit|aug|august|austin|australia|australian|austria|authentic|authentication" +
            "|author|authorities|authority|authorization|authorized|authors|auto|automated|automatic|automatically|automati" +
            "on|automobile|automotive|autos|autumn|av|availability|available|avatar|ave|avenue|average|aviation|avoid|awake" +
            "|award|awarded|awards|aware|awareness|away|awesome|axis|ba|babe|babes|babies|baby|bachelor|back|background|bac" +
            "kup|bad|bag|bags|bahamas|baker|balance|balanced|ball|balls|baltimore|ban|band|bands|bandwidth|bang|bangladesh|" +
            "bank|banking|bankruptcy|banks|banner|bar|barbara|barcelona|bargain|bargains|barnes|barry|bars|base|baseball|ba" +
            "sed|baseline|basic|basically|basics|basin|basis|basket|basketball|baskets|bass|bath|bathroom|batteries|battery" +
            "|battle|bay|bbc|bc|be|beach|beads|beam|bear|bearing|bears|beast|beat|beatles|beautiful|beauty|became|because|b" +
            "ecome|becomes|becoming|bed|bedding|bedroom|bedrooms|beds|beef|been|beer|before|began|begin|beginning|begins|be" +
            "half|behavior|behaviour|behind|beijing|being|belgium|belief|believe|believed|believes|believing|bell|belong|be" +
            "low|belt|ben|bench|bend|beneath|benefit|benefits|benjamin|berkeley|berlin|beside|besides|best|bestiality|bests" +
            "ellers|bet|beta|better|betting|between|beyond|bi|bible|bibliography|bid|bidder|bidding|bids|big|bigger|biggest" +
            "|bike|bikes|bikini|bill|billing|billion|bills|billy|bin|binary|binding|bingo|bio|biography|biological|biology|" +
            "biotechnology|bird|birds|birmingham|birth|birthday|bishop|bit|bits|biz|bizrate|black|blackjack|blade|blair|bla" +
            "nk|blast|blend|blind|block|blocks|blog|blogger|blogging|blogs|blonde|blood|blow|blowjob|blowjobs|blue|blues|bl" +
            "uetooth|blvd|bmw|board|boards|boat|boats|bob|bobby|bodies|body|bold|bomb|bond|bondage|bonds|bone|bonus|boob|bo" +
            "obs|book|booking|bookmark|books|bookstore|boost|boot|boots|booty|border|borders|born|boss|boston|both|botswana" +
            "|bottle|bottom|bought|bound|boundaries|boundary|bout|bow|bowl|bowling|box|boxes|boy|boys|bp|bracelet|brad|brai" +
            "n|brake|branch|branches|brand|brands|brass|brazil|brazilian|bread|break|breakfast|breaking|breaks|breast|breas" +
            "ts|breath|breathe|brian|bridge|brief|bright|brilliant|bring|bringing|brings|bristol|britain|british|britney|br" +
            "oad|broadband|broadcast|broadcasting|broadway|brochure|broke|broken|broker|brokers|bronze|brooklyn|brooks|brot" +
            "her|brothers|brought|brown|browse|browser|browsing|bruce|brunswick|brush|bs|bt|buddy|budget|buffalo|buffer|bug" +
            "|bugs|build|builder|builders|building|buildings|built|bukkake|bulgaria|bulk|bull|bulletin|bunch|burden|bureau|" +
            "burn|burning|burns|bus|bush|business|businesses|busty|busy|but|butt|butter|butterfly|button|buttons|butts|buy|" +
            "buyer|buyers|buying|by|byte|bytes|ca|cab|cabinet|cable|cables|cache|cached|cad|cafe|cake|cal|calcium|calculate" +
            "|calculated|calculation|calculator|calendar|calendars|calgary|california|call|called|calling|calls|cam|cambrid" +
            "ge|camcorder|camcorders|came|camel|camera|cameras|camp|campaign|campbell|camping|camps|campus|cams|can|canada|" +
            "canadian|cancel|cancer|candidate|candidates|candle|candles|candy|canon|cant|canvas|canyon|cap|capabilities|cap" +
            "ability|capable|capacity|cape|capital|caps|captain|capture|car|carbon|card|cards|care|career|careers|careful|c" +
            "arefully|cargo|caribbean|carl|carol|carolina|carpet|carried|carrier|carriers|carry|carrying|cars|cart|carter|c" +
            "artoon|cartoons|cartridge|cartridges|case|cases|cash|casino|casinos|cassette|cast|castle|casual|cat|catalog|ca" +
            "talogue|catch|categories|category|catering|catherine|catholic|cats|caught|cause|caused|causes|causing|cb|cbs|c" +
            "c|cd|cds|ce|cedar|ceiling|celebrate|celebration|celebrities|celebrity|cell|cells|cellular|cemetery|census|cent" +
            "|center|centers|central|centre|centres|cents|century|ceo|ceramic|ceremony|certain|certainly|certificate|certif" +
            "icates|certification|certified|chad|chain|chains|chair|chairman|chairs|challenge|challenges|challenging|chambe" +
            "r|champion|championship|chance|change|changed|changes|changing|channel|channels|chapel|chapter|chapters|char|c" +
            "haracter|characteristics|characters|charge|charged|charger|charges|charity|charles|charlie|charlotte|charm|cha" +
            "rt|charter|charts|chase|chat|cheap|cheapest|cheat|cheats|check|checked|checking|checkout|checks|cheese|chef|ch" +
            "emical|chemicals|chemistry|cherry|chest|chevrolet|chi|chicago|chicken|chief|child|childhood|children|chile|chi" +
            "na|chinese|chip|chips|chocolate|choice|choices|choose|choosing|chose|chosen|chris|christ|christian|christians|" +
            "christmas|christopher|chrome|chronic|chuck|church|churches|cialis|cincinnati|cinema|circle|circuit|circumstanc" +
            "es|cisco|citation|cited|cities|citizen|citizens|city|citysearch|civic|civil|claim|claimed|claims|clark|class|c" +
            "lasses|classic|classical|classics|classification|classified|classifieds|classroom|clause|clay|clean|cleaner|cl" +
            "eaning|clear|clearance|clearly|clerk|cleveland|click|clicking|client|clients|climate|climbing|clinic|clinical|" +
            "clinton|clip|clips|clock|clone|close|closed|closely|closer|closing|cloth|clothes|clothing|cloud|cloudy|club|cl" +
            "ubs|cluster|cnet|cnn|co|coach|coaching|coal|coalition|coast|coastal|coat|cock|cocks|cod|code|codes|coding|coff" +
            "ee|coin|coins|cold|cole|collaboration|collaborative|colleagues|collect|collected|collectibles|collecting|colle" +
            "ction|collections|collective|collector|college|colleges|collins|colombia|color|colorado|colored|colors|colour|" +
            "columbia|columbus|column|columns|com|combat|combination|combine|combined|combo|come|comedy|comes|comfort|comfo" +
            "rtable|comic|comics|coming|command|commander|commands|comment|commentary|comments|commerce|commercial|commissi" +
            "on|commissioner|commit|commitment|committed|committee|committees|common|commonly|commons|commonwealth|communic" +
            "ate|communication|communications|communities|community|comp|compact|companies|company|compaq|comparative|compa" +
            "re|compared|comparison|compatibility|compatible|compensation|compete|competition|competitive|compilation|compi" +
            "led|complaint|complaints|complete|completed|completely|completion|complex|complexity|compliance|comply|compone" +
            "nt|components|composed|composite|composition|compound|comprehensive|compressed|compression|computer|computers|" +
            "computing|con|concentration|concept|concepts|concern|concerned|concerning|concerns|concert|concluded|conclusio" +
            "n|conclusions|concrete|condition|conditioning|conditions|conduct|conducted|conference|conferences|confidence|c" +
            "onfidential|configuration|configure|confirm|confirmation|confirmed|conflict|congo|congress|connect|connected|c" +
            "onnecticut|connecting|connection|connections|connectivity|connector|consent|consequences|conservation|conserva" +
            "tive|consider|considerable|consideration|considerations|considered|considering|consistent|consists|console|con" +
            "solidated|consolidation|constant|constantly|constitute|constitutes|constitution|constitutional|constraints|con" +
            "structed|construction|consult|consultant|consultants|consultation|consulting|consumer|consumers|consumption|co" +
            "ntact|contacts|contain|contained|container|containing|contains|contemporary|content|contents|contest|contests|" +
            "context|continental|continue|continued|continues|continuing|continuous|contract|contractor|contractors|contrac" +
            "ts|contrast|contribute|contributed|contribution|contributions|contributors|control|controlled|controller|contr" +
            "ols|convenience|convenient|convention|conventional|conversation|conversion|convert|converted|converter|cook|co" +
            "okie|cookies|cooking|cool|cooling|cooper|cooperation|cooperative|coordination|coordinator|copies|copper|copy|c" +
            "opyright|cord|core|corn|corner|corp|corporate|corporation|corporations|corps|correct|correction|corrections|co" +
            "rrectly|correspondence|corresponding|cosmetic|cost|costa|costs|costume|cottage|cotton|could|couldnt|council|co" +
            "unsel|counseling|count|counter|counters|counties|countries|country|counts|county|couple|couples|coupon|coupons" +
            "|course|courses|court|courtesy|courts|cover|coverage|covered|covering|covers|cox|cpu|crack|craft|crafts|craig|" +
            "crash|crazy|cream|create|created|creates|creating|creation|creative|creator|credit|credits|creek|crew|cricket|" +
            "crime|crimes|criminal|crisis|criteria|critical|criticism|critics|crm|croatia|crop|cross|crossing|crowd|crown|c" +
            "rucial|cruise|cruises|cry|crystal|ct|cuba|cultural|culture|cultures|cum|cup|cups|cure|currency|current|current" +
            "ly|curriculum|curve|custom|customer|customers|customize|customized|customs|cut|cute|cuts|cutting|cv|cyber|cycl" +
            "e|cycling|cyprus|czech|da|dad|daddy|daily|dakota|dale|dallas|dam|damage|damaged|damages|damn|dan|dance|dancing" +
            "|danger",
        "dangerous|daniel|danish|dark|darkness|das|data|database|databases|date|dated|dates|dating|daughter|dave|david|" +
            "davis|dawn|day|days|dc|de|dead|deadline|deal|dealer|dealers|dealing|deals|dean|dear|death|deaths|debate|debian" +
            "|debt|debug|dec|decade|decades|december|decide|decided|decision|decisions|deck|declaration|declared|decline|de" +
            "cor|decrease|dedicated|deemed|deep|deer|default|defence|defendant|defense|define|defined|definitely|definition" +
            "|definitions|degree|degrees|del|delaware|delay|delayed|delays|delete|deleted|delhi|deliver|delivered|delivers|" +
            "delivery|dell|delta|deluxe|demand|demands|demo|democracy|democratic|democrats|demonstrate|demonstrated|demonst" +
            "ration|den|denied|denmark|dennis|density|dental|denver|department|departments|departure|depend|dependent|depen" +
            "ding|depends|deployment|deposit|depot|depression|depth|deputy|der|derived|des|describe|described|describes|des" +
            "cription|descriptions|desert|design|designated|designed|designer|designers|designing|designs|desire|desired|de" +
            "sk|desktop|desktops|desperate|despite|destination|destinations|destiny|destroy|destroyed|destruction|detail|de" +
            "tailed|details|detected|detection|determination|determine|determined|determining|detroit|deutsch|dev|develop|d" +
            "eveloped|developer|developers|developing|development|developments|deviant|device|devices|devil|devotion|di|dia" +
            "betes|diagnosis|diagnostic|diagram|dial|dialog|dialogue|diameter|diamond|diamonds|diary|dick|dicke|dicks|dicti" +
            "onary|did|didnt|die|died|diego|diesel|diet|diff|differ|difference|differences|different|difficult|difficulties" +
            "|difficulty|digest|digital|dildo|dildos|dimension|dimensional|dimensions|dining|dinner|direct|directed|directi" +
            "on|directions|directive|directly|director|directories|directors|directory|dirty|disabilities|disability|disabl" +
            "ed|disaster|disc|discharge|discipline|disclaimer|disclosure|discount|discounted|discounts|discover|discovered|" +
            "discovery|discrimination|discs|discuss|discussed|discussion|discussions|disease|diseases|dish|disk|disney|diso" +
            "rder|disorders|dispatched|display|displayed|displaying|displays|disposal|dispute|distance|distinct|distributed" +
            "|distribution|distributor|district|districts|diverse|diversity|divided|divine|diving|division|divorce|dj|dna|d" +
            "ns|do|doc|docs|doctor|doctors|document|documentary|documentation|documents|dodge|does|doesnt|dog|dogs|doing|do" +
            "ll|dollar|dollars|dolls|domain|domains|domestic|dominican|don|donald|donate|donation|donations|done|dont|door|" +
            "doors|dos|dose|dot|double|doubt|doug|douglas|down|download|downloaded|downloads|downtown|dozen|dr|draft|drag|d" +
            "ragon|drama|draw|drawing|drawings|drawn|dream|dreams|dress|drew|drink|drinking|drinks|drive|driven|driver|driv" +
            "ers|drives|driving|drop|dropped|drug|drugs|drum|drunk|dry|du|dual|dublin|due|duke|duration|durham|during|dust|" +
            "dutch|duties|duty|dvd|dvds|dying|dynamic|dynamics|each|eagle|ear|earlier|early|earn|earned|earnings|earrings|e" +
            "arth|ease|easier|easily|east|eastern|easy|eat|eating|ebay|ebony|echo|ecology|economic|economics|economy|ed|edg" +
            "e|edinburgh|edit|edited|editing|edition|editions|editor|editorial|editors|education|educational|edward|edwards" +
            "|ee|effect|effective|effectively|effectiveness|effects|efficiency|efficient|effort|efforts|egg|eggs|egypt|eigh" +
            "t|either|ejaculation|el|elected|election|elections|electric|electrical|electricity|electron|electronic|electro" +
            "nics|elegant|element|elementary|elements|eligibility|eligible|eliminate|elite|elizabeth|else|elsewhere|em|emai" +
            "l|emails|embedded|emergency|emerging|eminem|emission|emissions|emotion|emotional|emphasis|empire|employed|empl" +
            "oyee|employees|employer|employers|employment|empty|en|enable|enabled|enables|enabling|encoding|encourage|encou" +
            "raged|encryption|encyclopedia|end|ended|ending|ends|enemy|energy|enforcement|eng|engage|engaged|engagement|eng" +
            "ine|engineer|engineering|engineers|engines|england|english|enhance|enhanced|enhancement|enjoy|enjoyed|enlarge|" +
            "enough|enrollment|ensure|ensuring|ent|enter|entered|entering|enterprise|enterprises|entertainment|entire|entir" +
            "ely|entities|entitled|entity|entrance|entries|entry|environment|environmental|environments|epa|episode|epson|e" +
            "qual|equally|equation|equations|equipment|equipped|equity|equivalent|er|era|eric|ericsson|erotic|error|errors|" +
            "es|escape|escort|especially|espn|essay|essays|essential|essentially|essentials|est|establish|established|estab" +
            "lishing|establishment|estate|estimate|estimated|estimates|et|etc|eternity|ethernet|ethical|ethics|ethnic|eu|eu" +
            "ro|europe|european|evaluate|evaluated|evaluation|evans|eve|even|evening|event|events|eventually|ever|every|eve" +
            "rybody|everyday|everyone|everything|everywhere|evidence|evil|evolution|ex|exact|exactly|exam|examination|exami" +
            "ne|examined|example|examples|exceed|excel|excellence|excellent|except|exception|exceptional|excerpt|excess|exc" +
            "hange|exchanges|excited|exciting|exclude|excluding|exclusive|execution|executive|exercise|exercises|exhibit|ex" +
            "hibition|exist|existence|existing|exists|exit|exotic|expand|expanded|expanding|expansion|expect|expectations|e" +
            "xpected|expenditure|expenditures|expense|expenses|expensive|experience|experienced|experiences|experiment|expe" +
            "rimental|experiments|expert|expertise|experts|explain|explained|explains|explanation|explicit|exploration|expl" +
            "ore|explorer|export|exports|exposed|exposure|express|expressed|expression|extend|extended|extension|extensions" +
            "|extensive|extent|exterior|external|extra|extract|extras|extreme|extremely|eye|eyes|fabric|face|faced|faces|fa" +
            "cial|facilitate|facilities|facility|facing|fact|factor|factors|factory|facts|faculty|fail|failed|fails|failure" +
            "|fair|fairly|faith|fake|fall|falling|falls|false|fame|familiar|families|family|famous|fan|fans|fantastic|fanta" +
            "sy|far|faraway|farm|farmer|farmers|farms|fashion|fast|faster|fat|father|fault|favor|favorite|favorites|favouri" +
            "te|fax|fda|fe|fear|feature|featured|features|featuring|feb|february|fed|federal|federation|fee|feed|feedback|f" +
            "eeding|feeds|feel|feeling|feelings|feels|fees|feet|fell|fellow|felt|female|ferry|festival|fetish|few|fewer|fi|" +
            "fiber|fiction|field|fields|fifth|fig|fight|fighting|figure|figures|file|filed|filename|files|filing|fill|fille" +
            "d|filling|film|films|filter|filtering|filters|final|finally|finance|financial|financing|find|finder|finding|fi" +
            "ndings|finds|fine|finest|finger|fingering|fingers|finish|finished|finland|fire|firefox|firewall|firm|firms|fir" +
            "st|fiscal|fish|fisher|fishing|fit|fitness|fits|five|fix|fixed|flag|flags|flash|flashing|flat|fleet|flexibility" +
            "|flexible|flickr|flight|flights|flood|floor|floral|florence|florida|florist|florists|flow|flower|flowers|flows" +
            "|flu|fluid|fly|flying|fm|foam|focus|focused|focuses|fold|folder|folk|folks|follow|followed|following|follows|f" +
            "ont|fonts|food|foods|foot|football|footwear|for|force|forced|forces|ford|forecast|foreign|forest|forever|forge" +
            "t|forgot|forgotten|form|formal|format|formation|formats|formed|former|formerly|forms|formula|fort|forth|fortun" +
            "e|forum|forums|forward|foster|found|foundation|founded|founder|four|fourth|fox|frame|framed|frames|framework|f" +
            "rance|franchise|francis|francisco|frank|franklin|fraud|fred|free|freedom|freeware|french|frequency|frequent|fr" +
            "equently|fresh|friday|friend|friendly|friends|friendship|from|front|frozen|fruit|ftp|fuck|fucked|fucking|fuel|" +
            "full|fully|fun|function|functional|functionality|functions|fund|fundamental|funded|funding|funds|funeral|funny" +
            "|furniture|further|furthermore|fusion|future|ga|gadgets|gain|gained|gains|galleries|gallery|gambling|game|game" +
            "s|gaming|gamma|gang|gap|garage|garden|gardening|gardens|gary|gas|gate|gates|gateway|gathering|gauge|gave|gay|g" +
            "ear|gel|gen|gender|gene|genealogy|general|generally|generate|generated|generation|generator|generic|genes|gene" +
            "tic|genetics|genre|genuine|geographic|geography|george|georgia|german|germany|get|gets|getting|ghost|giant|gif" +
            "t|gifts|girl|girls|give|given|gives|giving|glad|glance|glasgow|glass|glasses|glen|global|globe|glory|glossary|" +
            "gloves|gm|gnome|gnu|go|goal|goals|god|goes|going|gold|golden|golf|gone|gonna|good|goodbye|goods|google|gordon|" +
            "gospel|got|goto|gotta|gourmet|governance|governing|government|governmental|governments|governor|gps|grace|grad" +
            "e|grades|graduate|graduation|graham|grain|grand|grant|granted|grants|graph|graphic|graphics|grass|gratis|gray|" +
            "great|greater|greatest|greatly|greece|greek|green|greeting|greg|grew|grey|grid|grill|grocery|gross|ground|grou" +
            "nds|group|groups|grove|grow|growing|grown|growth|guarantee|guaranteed|guard|guardian|guess|guest|guests|guidan" +
            "ce|guide|guided|guidelines|guides|guilty|guinea|guitar|gulf|gun|guns|guy|guys|gym|ha|habitat|hacker|had|hadnt|" +
            "hair|hairy|half|hall|halloween|hamilton|hampshire|hampton|hand|handbook|handheld|handle|handling|hands|hang|ha" +
            "nging|happen|happened|happening|happens|happy|harbor|hard|hardcore|hardcover|harder|hardware|harm|harmony|harr" +
            "is|harrison|harry|harvard|harvest|has|hasnt|hat|hate|hats|have|haven|havent|having|hawaii|hazardous|he|head|he" +
            "aded|header|heading|headlines|headquarters|heads|headset|healing|health|healthcare|healthy|hear|heard|hearing|" +
            "heart|heartbeat|hearts|heat|heather|heating|heaven|heavy|hebrew|height|heights|held|helen|hell|hello|help|help" +
            "ed|helpful|helping|helps|hence|henry|her|herald|herbal|here|herein|heritage|hero|heroes|herself|hes|hewlett|he" +
            "y|hi|hidden|hide|high|higher|highest|highlight|highlights|highly|highway|hiking|hill|hills|hilton|him|himself|" +
            "hip|hire|his|hispanic|historic|historical|history|hit|hits|hiv|ho|hobbies|hockey|hold|holder|holders|holding|h" +
            "oldings|holds|hole|holes|holiday|holidays|holland|hollywood|holy|home|homepage|homes|homework|hon|honda|honest" +
            "|honey|hong|honolulu|honor|hood|hook|hop|hope|hopefully|hopes|horizontal|horny|horror|horse|horses|hospital|ho" +
            "spitality|hospitals|host|hosted|hosting|hosts|hot|hotel|hotels|hour|hours|house|household|households|houses|ho" +
            "usewares|housing|houston|how|howard|however|hp|hr|html|http|hub|hudson|huge|human|humans|humor|hundred|hundred" +
            "s|hungary|hunt|hunter|hunting|hurricane|hurt|husband|hybrid|i|ia|ian|ibm|ice|iceland|icon|icons|id|idaho|idea|" +
            "ideal|ideas|identical|identification|identified|identify|identifying|identity|ieee|if|ignore|il|ill|illegal|il" +
            "linois|illness|illustrated|im|image|images|imagine|imaging|immediate|immediately|immigration|impact|impacts|im" +
            "perial|implement|implementation|implemented|implementing|implications|implied|import|importance|important|impo" +
            "rts|imposed|impossible|impressive|improve|improved|improvement|improvements|improving|in|inc|incest|inch|inche" +
            "s|incident|include|included|includes|including|inclusion|inclusive|income|incorporated|increase|increased|incr" +
            "eases|increasing|increasingly|incredible|indeed|independence|independent|index|indexed|india|indian|indiana|in" +
            "dianapolis|indians|indicate|indicated|indicates|indicator|indicators|individual|individuals|indonesia|indoor|i" +
            "nduced|industrial|industries|industry|infant|infection|infinity|influence|info|inform|information|informationa" +
            "l|informed|infrastructure|ing|ingredients|initial|initially|initiative|initiatives|injection|injuries|injury|i" +
            "nk|inkjet|inn|inner|innovation|innovative|inns|input|inquiry|ins|insert|inside|insider|insight|inspection|insp" +
            "ired|install|installation|installed|installing|instance|instant|instantly|instead|institute|institution|instit" +
            "utional|institutions|instruction|instructional|instructions|instructor|instrument|instruments|insurance|intege" +
            "r|integrated|integration|integrity|intel|intellectual|intelligence|intelligent|intended|intensity|intensive|in" +
            "tent|inter|interaction|interactions|interactive|interest|interested|interesting|interests|interface|interfaces" +
            "|interim|interior|intermediate|internal|international|internet|interpretation|interracial|interval|interventio" +
            "n|interview|interviews|into|intro|introduce|introduced|introduction|inventory|invest|investigate|investigation" +
            "|investigations|investing|investment|investments|investor|investors|invite|invited|involve|involved|involvemen" +
            "t|involves|involving|ion|iowa|ip|ipod|iran|iraq|iraqi|ireland|irish|iron|is|isbn|islam|islamic|island|islands|" +
            "isle|isnt|isolated|israel|israeli|issue|issued|issues|it|italian|italy|item|items|its|itself|ive|ja|jack|jacke" +
            "t|jackets",
        "jackson|jacksonville|jam|jamaica|james|jan|jane|janet|january|japan|japanese|jason|java|javascript|jay|jazz|je" +
            "|jean|jeans|jeff|jefferson|jennifer|jerry|jersey|jessica|jesus|jet|jewelry|jewish|jews|jim|jimmy|job|jobs|joe|" +
            "joel|john|johnny|johnson|join|joined|joining|joint|joke|jokes|jon|jonathan|jones|jordan|jose|joseph|josh|journ" +
            "al|journals|journey|joy|jr|juan|judge|judges|judgment|judicial|juice|julie|july|jump|jun|junction|june|junior|" +
            "jurisdiction|jury|just|justice|justin|juvenile|kansas|karen|kate|katrina|keep|keeping|keeps|keith|kelly|ken|ke" +
            "nnedy|kenneth|kent|kentucky|kenya|kept|kernel|kerry|kevin|key|keyboard|keys|keyword|keywords|kick|kid|kids|kil" +
            "l|killed|killer|killing|kim|kind|kinda|kinds|king|kingdom|kings|kingston|kiss|kit|kitchen|kits|knew|knife|knig" +
            "ht|know|knowing|knowledge|known|knows|kodak|kong|korea|korean|la|lab|label|labels|labor|laboratories|laborator" +
            "y|labour|labs|lack|ladies|lady|laid|lake|lakes|lambda|lamp|lamps|lan|land|lands|landscape|lane|lang|language|l" +
            "anguages|lanka|laptop|laptops|large|largely|larger|largest|larry|las|laser|last|lat|late|later|latest|latex|la" +
            "tin|latina|latter|laugh|launch|launched|laundry|laura|law|lawn|lawrence|laws|lawyer|lawyers|lay|layer|layers|l" +
            "ayout|lb|lbs|le|lead|leader|leaders|leadership|leading|leads|leaf|league|learn|learned|learning|lease|least|le" +
            "ather|leave|leaves|leaving|lebanon|lecture|lectures|led|lee|leeds|left|leg|legacy|legal|legend|legislation|leg" +
            "islative|legislature|legs|leisure|lemon|length|lens|lenses|les|lesbian|lesbians|less|lesson|lessons|let|lets|l" +
            "etter|letters|level|levels|lewis|li|liability|liable|lib|liberal|liberty|libraries|library|licence|license|lic" +
            "ensed|licenses|licensing|lie|lies|life|lifestyle|lifetime|lift|light|lighting|lights|like|liked|likely|likes|l" +
            "il|limit|limitations|limited|limits|limousines|lincoln|linda|line|linear|lines|lingerie|link|linked|linking|li" +
            "nks|linux|lion|lips|liquid|lisa|list|listed|listen|listening|listing|listings|lists|lite|literacy|literary|lit" +
            "erature|litigation|little|live|lived|liver|liverpool|lives|living|llc|lo|load|loaded|loading|loads|loan|loans|" +
            "local|locally|locate|located|location|locations|locator|lock|locked|lodge|lodging|log|logged|logging|logic|log" +
            "ical|login|logistics|logo|logos|lol|london|lonely|long|longer|look|looked|looking|looks|lookup|loop|loose|lope" +
            "z|lord|los|lose|losing|loss|losses|lost|lot|lots|lottery|lotus|louis|louisiana|louisville|lounge|love|loved|lo" +
            "vely|lover|lovers|loves|loving|low|lower|lowest|lp|ls|ltd|luck|lucky|luggage|luke|lunch|lung|luxembourg|luxury" +
            "|lycos|lynn|lyrics|ma|mac|machine|machinery|machines|macintosh|macro|mad|made|madison|madonna|madrid|magazine|" +
            "magazines|magic|magnetic|mail|mailing|main|maine|mainly|maintain|maintained|maintaining|maintenance|major|majo" +
            "rity|make|maker|makers|makes|making|malaysia|male|mall|malta|man|manage|managed|management|manager|managers|ma" +
            "naging|manchester|mandatory|manga|manhattan|manner|manual|manuals|manufacture|manufactured|manufacturer|manufa" +
            "cturers|manufacturing|many|map|maple|mapping|maps|mar|marc|march|margaret|margin|maria|marie|marine|mario|mark" +
            "|marked|market|marketing|marketplace|markets|marks|marriage|married|marriott|mars|marshall|mart|martin|mary|ma" +
            "ryland|mask|mason|mass|massachusetts|massage|massive|master|masters|mat|match|matches|matching|mate|material|m" +
            "aterials|math|mathematical|mathematics|matrix|matt|matter|matters|matthew|mature|max|maximum|may|maybe|mayor|m" +
            "c|md|me|meal|meals|mean|meaning|means|meant|measure|measured|measurement|measurements|measures|measuring|meat|" +
            "mechanical|mechanism|mechanisms|med|media|median|medical|medicare|medication|medications|medicine|medium|meet|" +
            "meeting|meetings|meets|mega|melbourne|melissa|melody|member|members|membership|membrane|memorabilia|memorial|m" +
            "emories|memory|memphis|men|mens|mental|mention|mentioned|menu|mercedes|merchandise|merchant|merchants|mercury|" +
            "merely|mesh|message|messages|messaging|messenger|met|meta|metabolism|metal|meter|meters|method|methodology|met" +
            "hods|metro|metropolitan|mexican|mexico|mg|mi|miami|mice|michael|michelle|michigan|micro|microsoft|microwave|mi" +
            "d|middle|midi|midnight|might|migration|mike|mile|miles|military|milk|mill|miller|million|millions|mills|milwau" +
            "kee|min|mind|minds|mine|mineral|mini|minimal|minimum|mining|minister|ministry|minneapolis|minnesota|minor|mino" +
            "rity|mint|minute|minutes|mirror|mirrors|miscellaneous|miss|missed|missing|mission|mississippi|missouri|mistake" +
            "|mit|mitchell|mitsubishi|mix|mixed|mixture|mo|mobile|mobility|mod|mode|model|modeling|models|modem|moderate|mo" +
            "derator|modern|modes|modification|modified|modify|module|modules|molecular|mom|moment|moments|moms|mon|monday|" +
            "money|monica|monitor|monitoring|monitors|monkey|monroe|monster|montana|montgomery|month|monthly|months|montrea" +
            "l|mood|moon|moonlight|moore|moral|more|moreover|morgan|morning|morocco|morris|mortality|mortgage|mortgages|mos" +
            "cow|most|mostly|motel|mother|mothers|motion|motor|motorcycle|motorola|motors|mount|mountain|mountains|mounted|" +
            "mounting|mouse|mouth|move|moved|movement|movements|moves|movie|movies|moving|mpeg|mph|mr|mrs|ms|mt|much|multi|" +
            "multimedia|multiple|municipal|murder|murphy|murray|muscle|museum|museums|music|musical|musicians|muslim|must|m" +
            "utual|my|myself|mystery|na|nail|naked|name|named|names|nancy|narrow|nasa|nascar|nashville|nation|national|nati" +
            "ons|nationwide|native|natural|naturally|nature|nav|navigate|navigation|navy|nba|ne|near|nearby|nearest|nearly|" +
            "nebraska|nec|necessarily|necessary|neck|necklace|need|needed|needs|negative|neighborhood|neil|neither|nelson|n" +
            "epal|net|netherlands|netscape|network|networking|networks|neutral|nevada|never|new|newcastle|newest|newly|newp" +
            "ort|news|newsletter|newsletters|newspaper|newspapers|newton|next|nfl|ng|ni|nice|nick|nigeria|night|nights|nike" +
            "|nikon|nine|nintendo|nipples|nissan|no|noble|nobody|node|nodes|noise|nokia|non|none|noon|nor|norfolk|normal|no" +
            "rmally|norman|north|northeast|northern|northwest|norton|norway|norwegian|nose|not|note|notebook|notebooks|note" +
            "d|notes|nothing|notice|noticed|notices|notification|notify|nov|nova|novel|november|now|nowhere|nuclear|nude|nu" +
            "ll|number|numbers|numerous|nurse|nursery|nurses|nursing|nutrition|nuts|nylon|o|oak|oakland|oasis|object|object" +
            "ive|objectives|objects|obligation|obligations|observation|observations|observed|observer|obtain|obtained|obvio" +
            "us|obviously|occasion|occasionally|occasions|occupation|occupational|occupied|occur|occurred|occurs|ocean|oct|" +
            "october|odd|odds|of|off|offensive|offer|offered|offering|offers|office|officer|officers|offices|official|offic" +
            "ials|offline|offset|offshore|often|oh|ohio|oil|oils|ok|okay|oklahoma|old|older|oldest|olive|oliver|olympic|oly" +
            "mpus|omaha|omega|on|once|one|ones|ongoing|online|only|ontario|onto|ooh|op|open|opened|opening|opens|opera|oper" +
            "ate|operated|operating|operation|operational|operations|operator|operators|opinion|opinions|opportunities|oppo" +
            "rtunity|opposed|opposite|opposition|opt|optical|optimal|optimization|option|optional|options|or|oracle|oral|or" +
            "ange|orchestra|order|ordered|ordering|orders|ordinary|oregon|org|organ|organic|organisation|organisations|orga" +
            "nization|organizational|organizations|organized|orgy|orientation|oriented|origin|original|originally|orlando|o" +
            "rleans|os|ot|other|others|otherwise|ottawa|our|ourselves|out|outcome|outcomes|outdoor|outdoors|outer|outlet|ou" +
            "tline|outlook|output|outreach|outside|outsourcing|outstanding|outta|oven|over|overall|overnight|overseas|overv" +
            "iew|own|owned|owner|owners|ownership|oxford|oxygen|oz|pa|pace|pacific|pack|package|packages|packaging|packard|" +
            "packed|packet|packing|packs|pad|pads|page|pages|paid|pain|paint|painted|painting|paintings|pair|pairs|pakistan" +
            "|pal|palace|palestinian|palm|pan|panama|panasonic|panel|panels|panties|pants|pantyhose|paper|paperback|papers|" +
            "par|para|paradise|paragraph|parallel|parameter|parameters|parent|parenting|parents|paris|parish|park|parker|pa" +
            "rking|parks|parliament|part|partial|participant|participants|participate|participating|participation|particula" +
            "r|particularly|parties|partly|partner|partners|partnership|partnerships|parts|party|pass|passage|passed|passen" +
            "ger|passes|passing|passion|passport|password|past|pat|patch|patches|patent|path|patient|patients|patrick|patte" +
            "rn|patterns|paul|pay|payable|payday|paying|payment|payments|paypal|pays|pc|pcs|pdf|peace|peak|pearl|pee|peeing" +
            "|peer|pen|penalty|pending|penis|penn|pennsylvania|pension|pentium|people|peoples|pepper|per|percent|percentage" +
            "|perfect|perfectly|perform|performance|performances|performed|performing|perfume|perhaps|period|periods|periph" +
            "erals|perl|permanent|permission|permissions|permit|permits|permitted|perry|person|personal|personality|persona" +
            "lized|personally|personals|personnel|persons|perspective|perspectives|peru|pet|pete|peter|petition|petroleum|p" +
            "ets|ph|pharmaceutical|pharmacy|phase|phd|phil|philadelphia|philip|philippines|philips|phillips|philosophy|phoe" +
            "nix|phone|phones|photo|photograph|photographer|photographs|photography|photos|photoshop|php|phrase|physical|ph" +
            "ysician|physicians|physics|physiology|pi|piano|pic|pick|picked|picks|pickup|picture|pictures|pie|piece|pieces|" +
            "pierre|pill|pills|pilot|pin|pine|pink|pioneer|pipe|pipeline|piss|pissing|pitch|pittsburgh|pixels|pizza|place|p" +
            "laced|placement|places|placing|plain|plan|plane|planet|planned|planner|planning|plans|plant|plants|plasma|plas" +
            "tic|plate|plates|platform|platforms|platinum|play|played|player|players|playing|plays|playstation|plaza|pleasa" +
            "nt|please|pleased|pleasure|plenty|plot|plug|plugin|plus|pm|po|pocket|podcast|poems|poetry|point|pointed|pointe" +
            "r|points|poker|poland|pole|police|policies|policy|polish|political|politics|poll|polls|pollution|polyphonic|po" +
            "nd|pool|poor|pop|popular|popularity|population|populations|porn|porno|port|portable|portal|portfolio|portion|p" +
            "ortions|portland|portrait|ports|portugal|portuguese|pos|position|positions|positive|possession|possibility|pos" +
            "sible|possibly|post|postage|postal|posted|poster|posters|posting|posts|pot|potential|potentially|potter|potter" +
            "y|pound|pounds|pour|poverty|powder|powell|power|powered|powerful|powers|pr|practical|practice|practices|prague" +
            "|prayer|pre|precious|precision|prefer|preference|preferences|preferred|pregnancy|pregnant|preliminary|premier|" +
            "premises|premium|preparation|prepare|prepared|preparing|prescribed|prescription|presence|present|presentation|" +
            "presentations|presented|presents|preservation|president|presidential|press|pressure|pretty|prevent|prevention|" +
            "preview|previews|previous|previously|price|priced|prices|pricing|pride|primarily|primary|prime|prince|princess" +
            "|principal|principle|principles|print|printable|printed|printer|printers|printing|prints|prior|priorities|prio" +
            "rity|prison|privacy|private|prize|pro|probability|probably|probe|problem|problems|procedure|procedures|proceed" +
            "|proceedings|process|processed|processes|processing|processor|processors|procurement|produce|produced|producer" +
            "|producers|produces|producing|product|production|productions|productivity|products|profession|professional|pro" +
            "fessionals|professor|profile|profiles|profit|profits|program|programme|programming|programs|progress|progressi" +
            "ve|prohibited|project|projection|projector|projects|promise|promote|promoting|promotion|promotional|promotions" +
            "|prompt|proof|proper|properly|properties|property|proportion|proposal|proposals|proposed|prospective|protect|p" +
            "rotected|protecting|protection|protective|protein|proteins|protocol|protocols|proud|prove|proved|proven|provid" +
            "e|provided|provider|providers|provides|providing|province|provincial|provision|provisions|proxy|psychological|" +
            "psychology|pty|pub|public|publication|publications|publish|published|publisher|publishers|publishing|puerto|pu" +
            "ll|pulled|pulse|pump|pumps|punk|pupils|purchase|purchased|purchases|purchasing|pure|purple|purpose|purposes|pu" +
            "rsuant|push|pussy|put|puts|putting|puzzle|puzzles|python|qualifications|qualified|qualify|quality|quantity|qua" +
            "ntum|quarter|quarterly|que|quebec|queen|queensland|queries|query|quest|question|questions|quick|quickly|quiet|" +
            "quit|quite|quiz|quote|quoted|quotes|ra|rabbit|race|races|rachel|racing|rack|radar|radiation|radio|radius|rail|" +
            "railroad",
        "railway|rain|rainbow|raise|raised|raising|raleigh|rally|ralph|ram|ran|ranch|random|range|ranges|ranging|rank|r" +
            "anked|ranking|rankings|rap|rape|rapid|rapidly|rare|rat|rate|rated|rates|rather|rating|ratings|ratio|raw|ray|re" +
            "|reach|reached|reaching|reaction|read|reader|readers|reading|reads|ready|real|reality|realize|realized|really|" +
            "realty|rear|reason|reasonable|reasons|recall|receipt|receive|received|receiver|receives|receiving|recent|recen" +
            "tly|reception|receptor|recipe|recipes|recipient|recognition|recognize|recognized|recommend|recommendation|reco" +
            "mmendations|recommended|record|recorded|recorder|recording|recordings|records|recover|recovery|recreation|recr" +
            "eational|recruiting|recruitment|recycling|red|redeem|reduce|reduced|reducing|reduction|reed|ref|refer|referenc" +
            "e|references|referral|referred|refers|refinance|refine|reflect|reform|refund|refused|reg|regard|regarding|rega" +
            "rdless|regards|regime|region|regional|regions|register|registered|registration|registry|regular|regularly|regu" +
            "lation|regulations|regulatory|rehabilitation|rejected|related|relating|relation|relations|relationship|relatio" +
            "nships|relative|relatively|relay|release|released|releases|relevant|reliability|reliable|relief|religion|relig" +
            "ious|relocation|rely|remain|remained|remaining|remains|remarks|remember|remote|removal|remove|removed|removing" +
            "|renewal|rent|rental|rentals|rep|repair|repairs|repeat|repeated|replace|replaced|replacement|replies|reply|rep" +
            "ort|reported|reporter|reporting|reports|represent|representation|representative|representatives|represented|re" +
            "presenting|represents|reproduced|reproduction|republic|republican|reputation|request|requested|requests|requir" +
            "e|required|requirement|requirements|requires|requiring|res|rescue|research|researchers|reservation|reservation" +
            "s|reserve|reserved|reserves|reset|residence|resident|residential|residents|resistance|resistant|resolution|res" +
            "olve|resolved|resort|resorts|resource|resources|respect|respective|respectively|respond|respondent|respondents" +
            "|response|responses|responsibilities|responsibility|responsible|rest|restaurant|restaurants|restoration|restor" +
            "e|restricted|restrictions|result|resulted|resulting|results|resume|retail|retailer|retailers|retention|retired" +
            "|retirement|return|returned|returning|returns|reuters|rev|revealed|revenue|revenues|reverse|review|reviewed|re" +
            "viewer|reviews|revised|revision|revolution|rhode|rhythm|rica|rice|rich|richard|richmond|rick|rico|ride|rider|r" +
            "idge|riding|right|rights|ring|rings|rio|ripe|rise|rising|risk|risks|river|rivers|road|roads|rob|robert|roberts" +
            "|robin|robinson|robot|rochester|rock|rocks|rocky|rod|roger|rogers|role|roles|roll|rolling|rolls|rom|roman|roma" +
            "nce|romania|romantic|rome|ron|roof|room|rooms|root|roots|rose|roses|ross|rough|roulette|round|route|router|rou" +
            "tes|routine|routing|row|roy|royal|royalty|rpm|rubber|ruby|rugby|rule|rules|run|runaway|running|runs|rural|rush" +
            "|russell|russia|russian|ryan|sa|sacramento|sacred|sad|safari|safe|safety|said|sailing|saint|salad|salary|sale|" +
            "salem|sales|salmon|salon|salt|salvador|sam|same|sample|samples|sampling|samsung|samuel|san|sand|sandy|santa|sa" +
            "rah|sat|satellite|satisfaction|satisfied|satisfy|saturday|sauce|saudi|save|saved|saver|saving|savings|saw|say|" +
            "saying|says|scale|scales|scan|scanner|scanners|scenario|scene|scenes|schedule|scheduled|schedules|scheduling|s" +
            "cheme|schemes|scholarship|scholarships|school|schools|sci|science|sciences|scientific|scientists|scope|score|s" +
            "cored|scores|scoring|scotland|scott|scottish|screen|screening|screens|screenshots|script|scripts|scsi|se|sea|s" +
            "eal|sealed|sean|search|searches|searching|season|seasonal|seasons|seat|seating|seats|seattle|sec|second|second" +
            "ary|seconds|secret|secretary|secrets|section|sections|sector|sectors|secure|secured|securities|security|see|se" +
            "ed|seeds|seeing|seek|seeker|seeking|seeks|seem|seemed|seems|seen|sees|segment|select|selected|selecting|select" +
            "ion|self|sell|seller|sellers|selling|semester|semi|seminar|seminars|senate|senator|send|sender|sending|senior|" +
            "seniors|sense|sensitive|sensitivity|sensor|sent|sentence|seo|sep|separate|separated|separately|separation|sept" +
            "|september|sequence|sequences|serial|series|serious|seriously|serve|served|server|servers|serves|service|servi" +
            "ces|serving|session|sessions|set|sets|setting|settings|settlement|setup|seven|several|severe|sex|sexual|sexy|s" +
            "hadow|shall|shape|shaped|share|shared|shares|shareware|sharing|sharon|sharp|shaved|she|shed|sheep|sheet|sheets" +
            "|shelf|shell|shelter|shes|shield|shift|shine|ship|shipped|shipping|ships|shirt|shirts|shit|shock|shoe|shoes|sh" +
            "oot|shooting|shop|shopper|shoppers|shopping|shops|shore|short|shorts|shot|shots|should|shoulder|shouldnt|show|" +
            "showed|shower|showing|shown|shows|shut|si|sick|side|sides|siemens|sierra|sight|sigma|sign|signal|signals|signa" +
            "ture|signed|significance|significant|significantly|signs|silence|silent|silicon|silk|silver|similar|similarly|" +
            "simon|simple|simply|simpson|simulation|sin|since|sing|singapore|singer|singing|single|singles|sir|sister|siste" +
            "rs|sit|site|sites|sitting|situated|situation|situations|six|sixth|size|sized|sizes|ski|skiing|skill|skills|ski" +
            "n|skip|skirt|sky|skype|slave|sleep|sleeping|sleeve|slide|slightly|slim|slip|slot|slots|slow|slowly|slut|small|" +
            "smaller|smart|smile|smith|smoke|smoking|smooth|sms|snow|so|soap|soccer|social|societies|society|socket|soft|so" +
            "ftware|soil|solar|solaris|sold|soldier|soldiers|sole|solely|solid|solo|solomon|solution|solutions|solve|solvin" +
            "g|some|somebody|somehow|someone|something|sometimes|somewhat|somewhere|son|song|songs|sons|sony|soon|sophistic" +
            "ated|sorry|sort|sorted|sought|soul|sound|sounds|soundtrack|soup|source|sources|south|southeast|southern|southw" +
            "est|soviet|sox|spa|space|spaces|spain|spam|span|spanish|spanking|spare|spatial|speak|speaker|speakers|speaking" +
            "|spears|spec|special|specialist|specialists|specialized|specials|specialty|species|specific|specifically|speci" +
            "fication|specifications|specified|specify|specs|spectacular|spectrum|speech|speed|spend|spending|spent|spider|" +
            "spin|spirit|spiritual|split|spoke|spoken|sponsor|sponsored|sponsors|sport|sporting|sports|spot|spotlight|spots" +
            "|spouse|spray|spread|spring|springfield|springs|spy|spyware|sql|square|sr|sri|ss|st|stability|stable|stack|sta" +
            "dium|staff|stage|stages|stainless|stamp|stamps|stand|standard|standards|standing|stands|stanford|stanley|star|" +
            "starlight|starring|stars|start|started|starter|starting|starts|state|stated|statement|statements|states|static" +
            "|station|stations|statistical|statistics|stats|status|statute|statutory|stay|stayed|steam|steel|steering|stem|" +
            "step|stephen|steps|stereo|sterling|steve|steven|stewart|stick|still|stock|stockings|stocks|stone|stones|stood|" +
            "stop|stopped|stops|storage|store|stored|stores|stories|storm|story|straight|strain|strange|strap|strategic|str" +
            "ategies|strategy|stream|streaming|street|streets|strength|stress|stretch|strictly|strike|string|strings|strip|" +
            "stroke|strong|stronger|strongly|structural|structure|structures|struggle|stuart|stuck|stud|student|students|st" +
            "udied|studies|studio|studios|study|studying|stuff|stupid|style|styles|stylish|su|sub|subject|subjects|sublime|" +
            "submission|submissions|submit|submitted|subscribe|subscriber|subscribers|subscription|subscriptions|subsection" +
            "|subsequent|substance|substances|substantial|substitute|success|successful|successfully|such|suck|sucking|sudd" +
            "enly|sue|suffering|sufficient|sugar|suggest|suggested|suggestion|suggestions|suggests|suicide|suit|suitable|su" +
            "ite|suites|sum|summary|summer|summit|sun|sunday|sunglasses|sunny|sunset|sunshine|super|superior|supervision|su" +
            "pervisor|supplement|supplements|supplied|supplier|suppliers|supplies|supply|support|supported|supporting|suppo" +
            "rts|suppose|supposed|supreme|sur|sure|surf|surface|surgery|surgical|surprise|surprised|surrounding|surveillanc" +
            "e|survey|surveys|survival|susan|suspect|suspension|sustainable|sweden|swedish|sweet|swimming|swing|swiss|switc" +
            "h|switches|switching|switzerland|sydney|symbol|symbols|symphony|symposium|symptoms|syndicate|syndication|syndr" +
            "ome|syntax|synthesis|system|systems|ta|tab|table|tables|tablet|tabs|tag|tagged|tags|tail|taiwan|take|taken|tak" +
            "es|taking|tale|talent|tales|talk|talked|talking|talks|tall|tampa|tan|tank|tape|tapes|target|targeted|targets|t" +
            "ask|tasks|taste|taught|tax|taxes|taylor|te|tea|teach|teacher|teachers|teaching|team|teams|tears|tech|technical" +
            "|technique|techniques|technological|technologies|technology|ted|tee|teen|teenage|teens|teeth|tel|telecom|telec" +
            "ommunications|telephone|television|tell|telling|tells|temp|temperature|template|templates|temple|temporary|ten" +
            "|tend|tender|tennessee|tennis|term|terminal|termination|terms|territories|territory|terror|terrorism|terrorist" +
            "|terry|test|tested|testimonials|testimony|testing|tests|texas|text|textbooks|texts|th|thai|thailand|than|thank" +
            "|thanks|that|thats|the|theater|theaters|theatre|theft|their|them|theme|themes|themselves|then|theoretical|theo" +
            "ry|therapeutic|therapy|there|therefore|thereof|thermal|these|thesis|they|theyd|theyll|theyre|theyve|thick|thin" +
            "|thing|things|think|thinking|thinks|third|thirty|this|thomas|thompson|thomson|those|thou|though|thought|though" +
            "ts|thousand|thousands|thread|threaded|threads|threat|threats|three|threshold|throat|through|throughout|throw|t" +
            "hru|thumbnail|thumbs|thursday|thus|thy|ti|ticket|tickets|tie|tied|ties|tiffany|tiger|tight|til|till|tim|time|t" +
            "imely|times|timing|tin|tiny|tip|tips|tire|tired|tissue|tit|titans|title|titles|tits|to|tobacco|today|todd|toe|" +
            "together|toilet|tokyo|told|toll|tom|tommy|tomorrow|tone|toner|tones|tongue|tonight|tons|tony|too|took|tool|too" +
            "lbar|tools|top|topic|topics|tops|toronto|torture|toshiba|total|totally|totals|touch|tough|tour|tourism|tourist" +
            "|tournament|tours|toward|towards|tower|town|towns|township|toxic|toy|toyota|toys|trace|track|tracked|tracker|t" +
            "racking|tracks|trade|trademark|trademarks|trading|tradition|traditional|traffic|trail|trailer|trailers|trails|" +
            "train|trained|trainer|training|trans|transaction|transactions|transfer|transferred|transfers|transformation|tr" +
            "ansit|transition|translate|translation|transmission|transmitted|transport|transportation|travel|traveler|trave" +
            "ling|treasury|treat|treated|treatment|treatments|treaty|tree|trees|trek|trend|trends|tri|trial|trials|tricks|t" +
            "ried|trim|trip|triple|trips|troops|tropical|trouble|truck|trucks|true|truly|trunk|trust|trusted|truth|try|tryi" +
            "ng|ts|tu|tub|tube|tue|tuesday|tuition|tune|turbo|turkey|turkish|turn|turned|turner|turning|turns|tutorial|tuto" +
            "rials|tv|tvs|twelve|twenty|twice|twin|two|type|types|typical|typically|uh|uk|ukraine|ultimate|ultimately|ultra" +
            "|um|un|unable|unavailable|und|undefined|under|undergraduate|underground|underlying|understand|understanding|un" +
            "derstood|underwear|unemployment|unfortunately|uniform|union|unions|unique|unit|united|units|universal|universe" +
            "|universities|university|unix|unknown|unless|unlike|unlimited|unsubscribe|until|unto|unusual|up|upcoming|updat" +
            "e|updated|updates|upgrade|upgrades|upload|upon|upper|ups|urban|url|us|usa|usage|usb|use|used|useful|user|usern" +
            "ame|users|uses|using|usual|usually|utah|utilities|utility|uv|vacation|vacations|vacuum|val|valentine|valid|val" +
            "ley|valuable|value|values|valve|van|vancouver|variable|variables|variation|variations|variety|various|vary|vas" +
            "t|vat|vector|vegas|vegetables|vehicle|vehicles|velocity|vendor|vendors|venezuela|venture|venue|venues|verifica" +
            "tion|verified|verify|verizon|vermont|version|versions|versus|vertical|very|veterans|vi|via|viagra|vic|vice|vic" +
            "tim|victims|victor|victoria|victory|video|videos|vienna|vietnam|view|viewed|viewer|viewing|views|villa|village" +
            "|villas|vincent|vintage|vinyl|violation|violations|violence|violent|virgin|virginia|virtual|virtually|virus|vi" +
            "sa|visible|vision|visit|visited|visiting|visitor|visitors|visits|vista|visual|vital|vitamin|vitamins|vocal|voi" +
            "ce|voices|void|voltage|volume|volumes|voluntary|volunteer|volunteers|von|vote|voted|voters|votes|voting|voyeur" +
            "|vs|vulnerability|wa|wage|wait|waiting|wake|wales|walk|walked|walker|walking|wall|wallpaper|wallpapers|walls|w" +
            "alter|wanna|want|wanted|wants|war|ward|warehouse|warm|warner|warning|warrant|warranty|warren|wars|was|wash|was" +
            "hington",
        "wasnt|waste|watch|watched|watches|watching|water|waters|wave|waves|way|wayne|ways|we|weak|wealth|weapon|weapon" +
            "s|wear|wearing|weather|web|webmaster|website|websites|wed|wedding|weddings|wednesday|week|weekend|weekends|wee" +
            "kly|weeks|weight|weird|welcome|welfare|well|wellness|wells|went|were|werent|west|western|wet|weve|what|whateve" +
            "r|whats|wheel|wheels|when|whenever|where|whereas|whether|which|while|whilst|whisper|white|who|whoa|whole|whole" +
            "sale|whom|whos|whose|why|wide|widely|width|wife|wiki|wikipedia|wild|wildlife|will|william|williams|willing|wil" +
            "son|win|wind|window|windows|winds|wine|wines|wing|wings|winner|winners|winning|wins|winter|wire|wireless|wisco" +
            "nsin|wisdom|wise|wish|wishes|wishlist|with|within|without|witness|wizard|wolf|woman|women|won|wonder|wonderful" +
            "|wondering|wont|wood|wooden|woods|word|wordpress|words|work|worked|worker|workers|workforce|working|workplace|" +
            "works|workshop|workshops|world|worlds|worldwide|worry|worse|worship|worst|worth|would|wouldnt|wow|wrap|wrestli" +
            "ng|wright|write|writer|writers|writes|writing|written|wrong|wrote|ws|wyoming|xanax|xbox|xml|ya|yahoo|yamaha|ya" +
            "rd|yards|ye|yea|yeah|year|years|yellow|yes|yesterday|yet|yield|yo|yoga|york|yorkshire|you|youd|youll|young|you" +
            "nger|your|youre|yours|yourself|youth|youve|zealand|zero|zimbabwe|zip|zone|zones|zoo|zoom"
    )

    private val PACKED_CHUNKS = arrayOf(
        "00109300g00n0KZ12400g02B02Q02I02I00w0Gx09402Q02Q02Y09S0240D302Q02C02R02J04w0X602C02K02400x00x0aD0aL02R02B02402" +
            "Q12602B02Q02K00a00x00v02I02I02R00o02R02J09C00o0Gx02Q00v00g00g00o09C00o02K02400Y00o00v00h04a02Q00n00g00o02302J0" +
            "0n00o02B00g02B02C02J04w02Q02p02B00n00x02R02Q02C02J02R00g0aD12L12512L02B02J02302Q02J02B00n02Q02Q02Q02Q02J02J02K" +
            "02302J02Q0Gp02S0Ga0Gq0Gi02Q02I02302400a00X02I02Q02J12S12L02S02I02C12C02I00Z00h00Y09B00n02A02Q00n00n00p00Z02300" +
            "w00w00o00g02202202I02R02R09D0Ga00X02I00X00X00n00n00f00n00n00v00f04w04g04o04w00Y00f09400g02A02300Z00w02300g00o0" +
            "Gh02Q02Q00w0940Gi0Gq00Y00w00h02I00f00g02R0Gq09C02202I02B02I04w02A02A00Y09D02300Y00v00x02K02K03202C0I304o00f0GZ" +
            "02B0Gh00Y0CZ02J02R02R02K02402C02K02A02Q02Q00v0Gh00Y00f00g0Gp12K02S00x00w00H00h00Y00Y00g00x00o00g00Y00h00p0Gq09" +
            "C09300f00Y00f09509C02Q02Q02R02R02J00h00a02S02300Y00o00o02300Z04Y02Q02Q09S0I402400Y00a09B0Gh0Gh0Gh0GZ0Gh0Ah0320" +
            "2302Q02R02R0D300v02B02R02402A02I02A02R02I02B02I02R00g02R02K00i00x00x09C09K02I02I02202B02J02R12S02Q02J02S02B02I" +
            "02I02500g00f00o02400x00v02I00v0Gx09D0Ga04o04o04o00f00Z00p02300w09400x00x02B0940GZ00f00n00n00Y02I02I02R02R02202" +
            "J02B02I02I00Y00v00Y00h00p09C00w00w00v04w00n00v00Y00g02I00v00v00g02Q00v04w04w00v02Q02302Q02Q02R02R04w04w02I02R0" +
            "2R02Q02R02R02J02S12L02S0aD0aL02A02I02I02R02400v00o02R02R02302R00w0Ch0Gh00g02R02Q02Q02R02R02Q02Q02Q02Q02I02R02J" +
            "02B02B0Gp02302J02B02J02J0Gx0Gx00X00g00o00n00x0GZ00w00w00w00g02302B00Z02R0aD00Y02K0240XD0Gp00o00Y0Gq09S09508C10" +
            "i09K00o00g0320a602C0Gh04Y0GZ00p09C02I02Q02I02J02I02A02R02200g00w03200n00n00o00Y00Z00v04o04w00n00n00n02J00Y00w0" +
            "0w00f00n0Gh00f00n00n00w00f0Gx00v00g00Z00v00Y00f00Z09400g00o00n00Y00n00v02g00v04g00w00Z00w00g00w00w0Gh00w00v00v" +
            "04g00p00Z00g00X09303200X00v00n00f00f00g00n00v00v00o00h00Y02A02I02A02I02B00n00g04g04o00n00v00f00f02A02A02A02B02" +
            "I02Q02302302I03A00g00g02Q02I02I02I02B00f02A02200v00f00v00n02Q00x00x00h00Y02A02I02I00v02402p00v00Y00Y00g02A02I0" +
            "0X00g09500n00Y00g00n00n00Y00w00v00v02300f00g00g00n00Y00f00Z00g00Y03202409D0240n600n00n0Gh00v04Y00w00v00v00n04w" +
            "00v04w00n00f00v00v00n00n00v00v00n00Y00g00n00n00n00X04o04o00X00n04w0Gp0Cb00n00n00v00v00n00Y00o00Y00n00f00n00o00" +
            "n00f00w00n00n00v00g00w00v04g00v00v00v00Y00Y00o00f00v00g00v02300g00g00v00n00p00Z00v00X00f00g00v00o00X00n03200w0" +
            "0n00f00v00v00o00n00n00v02A02B00n00v00w00g00v00v00v00v00n00g00n00v00v00w00f00g00n00g00g00w04Y00n04o04w04h04Y02A" +
            "00v00g00Y00o00n00g00v00Y00o00v00f00n00Y00g00v00w00v03Q02Y00Y00w0GZ00Y00n00n00n00Y00o00g00o00v0J302400v00f00h00" +
            "v00g00Y00f00g00n00v00v00w00p00Y00Y00v00v00Y0GZ00g00o00v00X00Y00o00g00X00v00v00X00n00x00g00o00v00v00n02200v00f0" +
            "0h0Gx0Gq09C0Ga00Z00p00Z09400f00n00g00n00f00o04Z04p00f00g00Z00p00v02A00g00g00v00w00n00f00Z02C00g00Y00x00x00g00o" +
            "00Y00g00v00w00g00v09L09500h02400v00h00v00g00Y00f00g00n00n00f02A02I00g00Z04Y02C00f00g09400w00o00Z00p00Y00h00n00" +
            "v00Y02A02I00o00p00v00o00v02302J02Q00v00g00h00v00p0Gp00v0Gq0Ga00h00h00w00v00v00n00n00o00g0320DR03203203I03200Y0" +
            "0g0Gx09C02K02400f00n00Z0Ga00w00v00Y00o00g00Y00o00v00Z0CZ02R0Ga00g00Z02S02S0XD0Gp00n00f00n00f00g00n00o00p00h00Y" +
            "00h10y00v00n00n00o00g00g00o00g00Y00o00f00Z0XT00p00n00n00Y00o00Z00n00Y00w00f00v00Y00v00v00v00v00w00v00v00v00v00" +
            "g04w00v00n00v00h00p00Z00Y00v09300X0I300g00v00n04o00g00Y00Y02I00v00v00w00v00o00n00g00n00g00v00v00g00o00w00Z00f0" +
            "0w00v00v00o03R09400Z00g00w0Gq04Y02B00o00o00h00p00Y0Gx00w00g00f00n00n00v00v00o00w00h00w0XD0Gp0Gp04g00n00X00f00Y" +
            "00g00f00w00Y00v00o00v00g00w00w00w00g00w00h00g00v00v00v00f00v00n00Y00Y00g00v00n00g00n00Y00n00n00Y04w0Ah00X00v00" +
            "g00f09C00v00g00v00v00v00n00n00n00g00Y00f00n00n00f0aD12L00o02Q02J02K02B02B02J02J02300o00p00o02400Y09400o00o00Y0" +
            "2402R00g00o00f00w09C00g02I04Y00f00Z00n00w00i00w00w00g02I02302I00w0Ga00w00w02B02B02402Q02R02J02302J00g00Z00o0Gx" +
            "12S0aD0aL02K02400v00w0Gp0GZ04w02K02A02I02CGa602C09C02Q09C02K09C02I02Q02Q02Q02J02302B00w02402R02202R02R02I02R09" +
            "C00o09K02Q02B02302J02B00f09C00w00w02A02I02B02I00w02J02B02J02Q02B02C02J00w02J00x00q00x09C0aD02302A09C02I00w00Y0" +
            "0w02Q02J02S02B02B02J08502302Q0Gq09C02K02302D0aD0aL02J02C02R02Q00g12L0aD00w00Z0Gx0Gx09C09D02Q02J02B02Q02R02R09C" +
            "02B02302J02B04w04w02A02I02302B02I12500w00w00w00w00w09C02302J02J02C02S04w04Z04p04w00w02R02K09C09K02K02A02I02302" +
            "I02R02R02B02C09C02B00w02J02300v00Y00o00g00f00g00Y0aD12L0aD12500o00Y00Y0Gx00n00f00f00Y00v00x09C09K00f02Q02B02J0" +
            "2309S09C02R00v00Y00v02A00o00g00n00w00g00g00h00v00Y00o00o00o00Y00v00Y00g00o04g04o00v00o00v00Z00v00Y00p00o00h00o" +
            "00v0D300v00v00v00n00v00Y00f02Q02J02Q02B02B02J02300w00w00v00X00w00f00n00h00w02400h0Gi00w0Ah02300v00v00g00n00f00" +
            "g00n00o00X00g00v00Y00h00Y00o00f00v00v00f00Z00w00Z02C00n00g00Z00p0Gp0Gp00o00v00v00v00g03200Y00g00h00w00v00X00n0" +
            "0Y00Y02300f00w00f00o00o00p00f00f00v00g00Y00x00g00w00v00w00v00Y0Gx0Gq00v00o00v00g00Y00n00o00w00f00X00n03200X00n" +
            "04g00f00Y00o00g00n00f00f00v00v02Q04h00v02I00v02I02I02303I03J02B02J00v09C02I02A02A02Q00q00n00v00f02Q02Q02R02Q02" +
            "A02I00a09C09K02202I00f0Gh02202I02I02Q02J00Y02302J02J02400f00Y02Q02I02I00Y02409S0Gx0Gx0Gq09C00f02I04w00w00Z00g0" +
            "0Y02R02R02302I02R02B02I02R02R00Y02B00v00Z00X02I00v02I02I02I02B02J00w02A0Gq02I02302J02B02I02302J00v04w04w00w02Q" +
            "09C09K00Z02202I02B02A02I02I02J02B0aD02B02J02C02Q00v00n02R02R02402K02C02S02S00x02Q02J00g02B00X09K09S09S0Gh00g00" +
            "p0Gp02400o00o00Z00v00v00v0Ga00n00w00X00n02300g00w00v00Y00x00q00x00x00q00a02Q00h04Y04o02B02C02J00g00Y02Q02J02B0" +
            "2J02J02302302K02J02400Y08L09502J02300v02I00h02302302Q04p02Q02302J0240aD00v02Q02Q02B02J02I02J00v00v00Y02302J02Q" +
            "02202I02B02I02B02Q00w02Q02K09C02400w00w02Q02402J02A00g02B02Q02Y0CZ0DR00X00v00v00Y00o00x0950XD00x00n00n00w00n00" +
            "n00g00f00Y00o00n02A02I02R02C00f00o04w02B02J00f00v00f00n00v00v00v00g00v00n00w00f04o04p04o02g00g00n00v00n00g00Y0" +
            "0X00g00o00f00f00n00v00X00v00g00v00n00g00Y00o00n00g00v00v00n00n00f00v00X00X00g00g00X00v02h00g00g00v00v00o00Y0D3" +
            "0DJ00g02R02R00v00g00f00Z00Y00f00n00o00o00v00n00Z00Z00v00g00Y00v00g04Y00Z00Y02409S09S02400n00n00a00w00p00h02B02" +
            "J00Z09D00p09C09D00o00o00X02Q02J02402S02Q02402R00w00w00n00n00w00v00Y0aD00f02J02B02J02R02C0C503B0DS0DS00x00x0940" +
            "0x0X600i12S02Q02S00v04g00f02A02I02J02402B00h02B02J02B02C00x00Z02I02302J02302J02R00Y00f02B02J02J02C02B02J02J02B" +
            "0a600n00o00g00n00Z00Z02R00f02I02I02R00g08h08i08p00o00o00w02Q02Q02R03203I03I02Q02R02A02B00v00Y00o00h0Gp0Gq09S02" +
            "302400p02J00Z00w00o00Y02S0aD02S0D30Gp00g00g00Z02B02J02R02Q00Z02S00100Y00w00h02R00Y00o00v02Q02Q0230gi02202I02B0" +
            "2402J00v02R02R02C02S02Q00x0Gq00x00v0340240Gx00h00w00w04Y00Y00w09C12S12L0aD00o00n00g00g02Q02Q02500Y00Z0Ga08Z0Gh" +
            "0Gh0Gh00x00g09C00v02Q02302A0aD02B02J02B02J02I02A00x00x02Q02B02C00w04w02I02J02J02B02I02B02J09C02K0Gp0Gq02R09C02" +
            "Q02R02B02Q00w02R02I02J02B02B02Q09K02J02402K02Q02J02J02S02S02L02S0aD02S00w09J00w02A02I02I09C02R09C02A02300w00w0" +
            "2I02302Q02Q02B02I02J02B02J02J02Q02402B00Y04w00o02A02300X00n00w00v00v00o00g12S02K02400g00v00Y00o00Z00v00Z00f00n" +
            "00n00Y00f00Y00v00v00f00g00n00v00f02300p00Z00w00f00n02R00Z00f08Z00f00Y00o00n00g00v00Y00v00Y00v00Y00x00x00x00v0D" +
            "300X00f00Y00o00o00h0Ga0Ga00n00h09C00X00n04w00g00n00f00g00o00n00n00v00f00Y00v04g00Y00h00w00X00Y00X00Y00g00n00n0" +
            "0v00n00v00g00Y00o00f00n04g00n00g00f00n00g00f00n00Y00h00o00g00Z02Q02B02B00n00Y00g00o00n00f00w00Y00h00o00w00w04o" +
            "00Y0Gx00g00f00n00v00g00v00Y00g00v00w00v00n00v00v00n00n00v00g00v00v09500h00Y00v00v00n00f00g00w00Z00w00w00X00Y00" +
            "o00n00X00o00X00g02g00f00w00w00p00n00Y00v00v00Y00o00h00o00v00v00n00n00v04g04g00f00v00v00o00n04w00g00w02302Q02Q0" +
            "2B00f00g04w02B04w00n00Y00Z00n00Z00v00v00g00g00o00o00Y00n02B00o00Y00f00v00v00f00n00n04w00v04o00w02300v00g00n00n" +
            "00X00g04g00v00Z00w00Z00v00Y00n00Y00n00w00f00v00g00v0D300v00v00g00g00f00Y00f00g00h09500o00n09C00o00g00n00h00Y00" +
            "Z00Y0Gh00g00Y00X00w00f00n00n00p00Z00h00f00n00g00Y00f00v02I00g00h00o00Y00v00v00v04Y00h00n00n00X00f00f00f00Y00f0" +
            "9500h00a0Gx0Gq09C0Ga02R00n02R02R00Y00h09S02400n00Y00g00Z00v00v00g00v00w00v00v00f00n00n00g00n00g00n00v04Y00v00o" +
            "00f00g00n00Y00Z00n03A00f00X00X00f00n00n00n00g00n00g00v00f00Y00n03200n00g00g00g00v04Y00Y04Y00x00h00x0Gi00x00Z08" +
            "x00v00n00n00x09C00g00f00n00v00o00v00v00w00w00v00w00X00v00Y00w00Y00v00v00f00g00n00X00X00n00f00Z00v00n00n00v00v0" +
            "0n00X00g00f00v09309J00n00h00v00v00v00w00n00o04o00n00Y00Y02A00v00f00n00X00n00f00X0Gx00Y00n00w00f00Y00v00f09B00h" +
            "00Y00g00n04w02o00g00g00n00f00g00g00o00h00o00Y00Y00n02g04Z00Y04g00f00Z00w00h00Y00o00w00n00w00v00v00v00n00g00w00" +
            "g0I300x00X00n00o00Y00g04o04p00n04w00g00v04g00Y00f00n00g00v04w00v00v00Y00g00g00Y00Y00v00v00n00g00f02200v00v00g0" +
            "0g00v00v00Y00X00o00g00f02A00p00Y00o02Q00n00w00X00X00g00n00X00Y00w04w04w00Y04Y00g00f00n00g00f02Q00v00Y00n02R02R" +
            "02C00Z00v00v0AZ00X00o00Y00n00Y00o00g00o00n00f00n0GZ0Gp00o0Gp00Y00f04o00n04w00f00Y00w00Y00f09400Y00n00v00v00v00" +
            "Z00v09C00Y00Y00v00o04h09504p00v00o00g00v00v02A02I00Y00o00v04o04o00o04o00g00g00X00o03302Y02g0rC0r400n00g00n00g0" +
            "0o00Y00o00o00Z00v00Y00g0Gh00v00o00o00X00Y00g0Kh00v00o00g04o00n0GZ02302A02J02C24E12K12412D1240b400v03A00f00f03B" +
            "09300w0Gq00f00o00p03B00h0JS0J509C03Q03Q03C00x0XD0Gq0Gi09K03I03Q03R03R03Q03I03C03J03I03I03R03R03B00900v04w00v00" +
            "o00x03I03J03I03B03B03J04g13L03Q03Q02J03B02403C03I09S09S00w00w00Z00h0940XU00p0Gx0Gq0Gx0Ga0Gq09D09L09404g03Q03C0" +
            "0p00Z00w03B03400x00Y03A09C09D03I09400f03S03B03403K03K03B00p00Z00v04w00f00Y09C0Gq00n04w0J300n03Q03I03304w03B03J" +
            "03A09C03I03B00w00w00Z03I0Gx09C09D09K03B03C03J03300x00x03R00Z0Gq09C03403A09D03S03S03J02403J03Q03209C09K09K00w00" +
            "p00h00w0Gx0Gq00h03409T03B09D0Gx0bD09C00h09C0GZ0Gp00Y00Y09R09R09C09403Q13S0bD0bL03B03R03R03303J03Q03J03I03I03R0" +
            "3I03B00g00Z02Y04o03A03Q03300p00w00g00n0rC03A03R00o00o00f00w0Gq00h03300Y00o00o00v03B00Z00g00o00v03Q00n00X00v00w" +
            "00w00g0Gh00f02300n00f00f00w0Ga02A09J00g00Y0Gx00X00n00X00f00n00v00h00Z00Y00Y00Z00w00v00Z00w00n00f00Y00n00n00X00" +
            "g00f00Y00g00f00n00g00v00v00v00f00h00n00g03200w00v00g00o00Y00X00Y00f00n00o00w02B00v00Y03200v00f00g00f00Y09C00Y0" +
            "0v00w00g00h00w00g00v02300v00g00v00v00Y00f00Z00w00v02300Y00v00g00Y00g00X04o00n04o04o00v00n00n00f00n00Y00g00f00n" +
            "00Y00n00f00g00n00g00v00v00g00v00X00v00v00X00g00o00f00n04w00f03303B00X00n00g00o00Y0Gq0Ga00Y00n00v00o00Y00n00v00" +
            "v00Y00v00v00f00n00n04w00f00f00o00p00Y04w04w00n00Y00Y00w00Y00v00Y00v00v00v00Y00w04w00g02300Y00v00v00v00Y00Y00X0" +
            "0f00w00n00Y00o00X00Y00o04w00n00n00100n00Y00o0Gx00g00n00v00n00f00n00g00v00v00Y00n00n00g00h00Y00o00n00X00n00v00n" +
            "00Z00g00o09C0Gq0Ga00n00Y00g00v00n00o00v00h00p00v00g00o00v00v00Y00o00g00o00w00X09500h00n04h0GZ0Gp0GZ00w00w00w00" +
            "p00h00X00n00v04g04g00v00v00g00v00v00v00Y00v00f00w09K00p00w0Gp00g00Y00f00Z00n0GZ00v00v00g00v00w00g00v00o00Y00v0" +
            "0o00g00h00g00o00v00v00a0Ga00a09C00g00n00n00Y0Gh00n00g0L300X00n00o00g00n00f00n00g00Z04w04p02B02J04Z00v00v00n00g" +
            "00n00n00g00w00h04g02R00Y04o00f00g00Y00f00Y00v00v00g00v00w00v00v00o00n00v00n00g00v00o00v00v00v00Z00w00w0a50Gh00" +
            "n00n00n00Y00Y00o00n00g00X00Y00w02Y02w00p00v00Y00o00v00v00f0Gp00Z00w00f00w00X00v02A02402I0Gx00Y00n00n00h02302I0" +
            "Gh0Gp00w02R00f00g00f00f00Y02A02I02B00x00Y02400v00Y00o00v00g02300f00f00Y00f00o00o00x00Z00p00h04Z0Ga00Y02B00Y00h" +
            "00p09409K09509L09D00Y00v00g00g00v00f00v00v00x00g02302202A00Z00v00v00w00h0Gx00w00v00o00o00x00n00g00v00g00Y00p00" +
            "v00g00v09S02I00o00Y00o00v00v00o00g00v02C02K00v09D09S00w00v00Y00o00Y02A00v00h00X00Y00Y00P03200X00f00n00f00g00n0" +
            "0v00Y00o00x00x00o00h00v02C0Gi0Gq00n00Z00h00h0Gh09C09K00h00h00v00g00o00v00Y00g02300Z00Y00o0Gx04g0X502C00p00Z00w" +
            "00f00n00g00g00o00Y02J0Gp00w00w00Z00Y00v00o00p00h00Z00v00Y12D00g00Y00o00o09500o04Y09D00h0GZ03200X02300v00g02A00" +
            "h04Y0Cx0Gp00n00g00Y04w00v02B00v00f00n0Ga00v00f00Y00g00o00n02300f00n00n00f00h00Y00h00h00g00Z00Z09T09400Y02400v0" +
            "0w00w00Y00o09T00v00v00g00g09402302Q0AZ00g0D400v00v00Y00X00g02400n00n00g0Gh00o00g00x0Ga00g00n0XD0Gp0GZ00g00o024" +
            "00f00w00w00n00f00Y00Y00Z00Z00i00p00Y02200Y02302300v00Y00v09B00n00f04w00f00g00f02300g00g02300w02400o00p04Y00v00" +
            "Y02A00Y00o00g00Y0Gi09400o00v00g00o00o00g00v00v00n00n00w00w00n00Y00o00g04o0Ax00Y00o00n00v00v00Y09500h02C00Y00Y0" +
            "0Y00g02B02J00w00h02J00g00v00h00X03Q00Z00X00f00o00f00n00n00Y00Y00Y04g00g00g00h00o08p00o00h00a00Y00n0Gx08i00Y0CZ" +
            "00X00f02Y00w00Y02300v0950Ga00v00w00n00o00n00p0Gp00f00Y00g02A00v00p04w04w04h04w00g02300Y00X04h00w00Y00w00n04Z04" +
            "p04Z04p00g00v0Ch00f00X00v00v02400v00v00Y04g00f02300o00g00X00g0KZ00n00n00n00Z00f00f00f00f00w00g00Z00g00v03Q00g0" +
            "3Q00g04Y03B00n00v00v04w04w00o00v00g00w00w00p0XD0GZ00n00Y00g02300X04g00Z00n00f00Y00o00x00v00Z00o00g02B00v04g00X" +
            "00v00o02R00w02J02J00w09C09K09C09K02I02302A02I00x00a02B02502J09C08D0Gp02202I02I00g00v02300n00n00n00v02J00Y00o00" +
            "h00o00w00Z",
        "00p00p02B02J04g02Q02g00g00X02300f00n02Y03209400n00Y00w00o00Z02R02R0GZ02300f00v00f00n04h04g00Y02400Y00X00v00g00" +
            "o00h00o00Y0Gx0Gq0Gi09C09D09K0Ga0Gq02B02J09L09502I00x09C00v00h00h0WD00g00h00o00f00h00g00o00Z00Y00o00h00o0Ga00h0" +
            "0n00g02R0XD0XL0XD0XE0XL0Gp00Y0XD0Gq00h02C0250I300p00v00v00Y00o0Gp0GZ00Y08J00v04g04o04g02o00Y04w04g04w04w04w02o" +
            "03B03B00Y00g00Y0Gh08x08p0GZ00f00n00Y00o0Gx00o00h00n00X00v02R00v00o00p00h00o00v00w00g00v00n00n00n00o00n00f00v00" +
            "o00g00o00f00n0Gh00f00w09D00f00f0GZ09S00g00o00o00v0Gp00Y0Gx00o00f00Y0Gx0Gx0Gh02402K00w00h00w00w00w00v00Y00g00v0" +
            "0x00v00g02S02S12S12D0aD02403500o00Y00Y00o0Gx0Gx00v00Y00v00o00v00Z00o00g00g04w04o00v00v00v00o00w00v00w00w00w00g" +
            "00o00f00X00h04Y00g00w00w04g00n02Y02o0DR00v00v00f00X00g00f00f00Z00g00w00f09400g00h00g00o00Y00X02Q02J02Q00Z02A02" +
            "R02K02I02B02A02Q00p00p02K00f00x02B02J02Q02Q02J00Y00g00h09510q00a00p09B00o02J02J02200v00v00Y02B02C00v02w09D00Z0" +
            "0n0CZ00f09500w0Gp00w00w02400w00f00n04Y0Gx0240Gx02404o0Kx0AZ00n00h02B02J00w09500X02300v00v00v00v04w00Y00o00X00v" +
            "00o02A00f00n00w00f00f00v09B00v04g00v04g00v00o00o00Y00v00v00w00o00g00f00f00f00w00n00Y00g00n00v00v00Y00w00v00v04" +
            "g04o00g00X00n00Y00o00g00n04h00Y00w00n00n00Y00Y00v00n00g00v02g00X00w04w00o00Z00v00o00Y00v00Y00o00f02Q00p00Z00w0" +
            "2C0Gx00f00n02B0DS00n00f00f00v00Z09509C09K00f00Y00v00h00g12400g00o00o00w00v00h0Gp00v02B02J00p02B49500h00Z00v00o" +
            "00g00o00Y00o00g00v00v02B02400Y00Z00n00n00f00Z00Y00g00Y00o00h00o02g00h00w00p00n00f00X00w02B02200x00q02I00Z00w12" +
            "502A00p00h09C02A02I02B02I02B00w00w09C09K02J00w09C0Gx09C00v00Y00Y02Q02B04Y04o00x00a00v00v00o00g00n02404Z00f00v0" +
            "0w00h00h00p00v00h00o00Y00o00g00v00Y02K02400g00Z00w00n00X4950GZ00n00g00o02302J02I02J04w00w00p00h04Z04p02R02Q02Q" +
            "02302J02J02B00w02B02J09500w02B02C02K02304g04o00w00w04g04g04h04o04w02J02K00w02B02300w00w02Q02B02B02C02J00v00v00" +
            "Y00Z00p00Z02B02B02J02I02J02Q02J02B02B02J04g04o0Gh0Gp00n00n00n00g02I02J02302J02I02B00w02B02B02J00Y09D02400X00n0" +
            "0w09C09K00w00w00Z00p00h04Y00f00n00v00v00v00v00o00w00w00p00h00f00g00w00p02R00v00Y00v00v00g00g00o00g0XL0Gp0GZ00Z" +
            "00Z00g00Y00Z00X02Q00f04o00o00Y00v00g00o00v00Y00w00v00v00n00v00o00v00X00w00v00o00g00g00v04g09C0GZ00x00f04o04Y00" +
            "f04Y00n00n00g00Y00Y00v00f00f00v00g00n00o00g00v00v00g00o00v00v00o00Z00f00v00v00o00v00Y00g00o0GZ00X00X00X00v00v0" +
            "0g02B00n00Y00o00g00n00Y00f1340Gp0Gp00Y0GZ00f00g00i00o04g02Q02I02I02302I02B00w00Z02B02300Z00p02S09C0Gp0Gp09J0XD" +
            "0XL09K02I02J02302B02J02I02302309C09D02B02R02C00n02A02Q02Q02B02B00n00v02200x00q02B02I02I09R02A02Q02A02I02I00n02" +
            "I02B02R02I02A00g00h00o00Z00p09C00Z00Z00a09C09K10b2HE02J02J02B02B02J12S12S00p00a04Y02Q02Q02J00x0a602C02Q02B02R0" +
            "BC02202A02I02B02I02Q02302Q02B02I02I02B02B00v00g00o00v02A02I02Q02J03Q03Q02R02I02202Q03J02302B02Q09R0XD09L09L09K" +
            "09C09R09R09C02R02C09C02Q02J02Q03302J02R02R02J02C00n00Y02Q00p09C09K02I02I02I02Q00x00x09C00x02R02R09C02I02I02Q02" +
            "Q00w00p02Q02J02402I02R02R02Q02J0aM0a602C00v0Gx0Gx09C02A02J02J02Q02J02B02Q02A04g04Z04p02B02I02S02A02I02B02I00o0" +
            "0n02I0GZ0Gp02Q03202I02302I02I02B09C00n00g00Y00v00v00o00o00v00Y00n00Y00n00g00v00v00f00n00Y00v00n00g00v00v00Y00o" +
            "00n00n00n00w00w00g00h04w04Z00v00v00Y00n00Y00o00f00n00f00g00n00f00g02Q02402R00f00f00v00f00n00v00v00n00o00v00v02" +
            "Q00n00v00Y00v02A00g00X00X00g00Z0Ah00Y00Y00Y00f00n00f0GZ00g00n00g00v00g00Y00g00g00X09400o00n02300v00Y00n00g00v0" +
            "0o00Z00f00g00n00g02A00v0Gh00f00f00g00o00g04g00g00f00n00Y00Y00Y00v0Gx09C0Gp0GZ00Z00v00Y00n00n00Y00g00o00X00X00g" +
            "00n00f00n00f00Y00o02400f00n00g00o00o00h00f00n0Gx0Gx00f00n00X00w00p09S00x00v00f00n00n00g00o00v00w00f00g00n04w00" +
            "v00v04Y00X00X00f00n00f00v00o00g00g00h00o00v00g00v02B00v00o0Ga00o00w0Ga00w00g00o00Y00o02A02I02K02400X00n00n00g0" +
            "0v00Y00g00v00f00n00n00f00n00w02Q02J02B02B00v00f00Y00o00g02300Y0Gh0Gp00w00Z00n00Y00g00Y00o00v00p09500Y00v00w00Y" +
            "00v0Gx0Gq00a09C00v02300w00p04h00o00x00a00n00n00Y00o00n00w00p00g00g00o00v00v00g00o00x04w00g00g02A00v00h00Y04Y00" +
            "f00v00v00f00n00n04g00g00g00v00n00X00n00v00v00v00v00f00Y00n00n00v00f00v00v00g00v00v00v00v00v00X00n00v00g00v00Y0" +
            "0o00g00v00f00v00v00v00v00n00Y00w00X00n00Y00g00f00n00v00X00v00n00n00o02300v00Y00f00g00o00Z00n02S02S02500n00w00w" +
            "00h00v00Y00Z00a00g00g00Y00g09C00f00v00f0Gh00Y00g00g00o00X00Y00o00v00v00v00g0Gq09C09K00v00v00n00n00o00X00g00f00" +
            "n00f00v00v00X00v00n00v00g00n00n00Y00f00v00v00v00X00Y00v00f00Y00v00f00v00v00g00n0DR00X00X00v00Y00g02K02400w00v0" +
            "4g00f00Y02R00n00Y00o00f00Z00o04Y00h02B02J00n00g00f04Z04Y04g00g02I02w04g00f00f00n00n00Y00f12L00Y00v00o00v00f00n" +
            "00n04w00v00v00o00v03Q00g03Q00x00v00X00v00o00f00f00f00w00g00f00g00v00Y00o00g00n00v00g00x00x0Gp00o00Z00o02R0240X" +
            "D0XL0Gp0GZ00v02400g00v00n00n00g00v00Y00f00w0Gi00v00v00g00Y00o00o00v00g00v00v04w00v00v00X00n00f04o00n00X04g0DB0" +
            "0f00Y00X02w00v02400g00v00h00v00n00o00w00v00v00n00o00o00g00n00o00Y00f04w00g00n00v00o00Y00g00v00v00o00w00w00v00w" +
            "00g00o02C02R00v00w00w0Ga00X00n00f00f00g00f00v00g00v0GZ00g00n00g00w00v00f00v00o00v00f00n00n00v00v00v00o00f00n00" +
            "n00o00f00Y00v00f00n00v02R00p00Z00f00g00v00v00v00v00v00Y00v00f00n00v00v00f00Y00Y00h00Y00o00g00w00v00n00w00w00o0" +
            "0o0GZ0Gp00Y00h00v00o00f00n00w00X00n02Q00w02A02B02J02Q02J02I02302J02B02J00h00x00w00p02B0Gx02Q02B02400v00v00g00Z" +
            "00X00h02R00Y02Q02J02B02J02Q0Gp00v00h00v00v00f00Z00Y00w00f04Y04p00Y04w04g00Y02409C0Ga00x00x02I02302J02I02202Q02" +
            "J02B02Q02I02I02A00X00f00v00w00Z00h02I02I02B02R02202I02B00g02Q02B02C00g00w00v00g00f00v00v00o00g00p00Y00g00o00Z0" +
            "2C00o00x09C04g04w00x00g00o00X00n00g00o00w00n00n00n00n00f02g00v00g00v00g00f00w00n00v00v00g00v00f00Y00f00v00v00v" +
            "00w00p00w00v00v00v00v00v00o00Y00X00X00v00Y00o00g00f00n00n00v00h02Q02Q09D02K02400n00X00f04o00n00v00f00h91N0Gh0G" +
            "i00f00g00n00v00Z00w00w00g0Ga00f00n00Y09300w00f00h08C00n0Gq0Ga00Y0Gi00x00Y00v00o09L0Ga00g00v00w00v04w00v02w00X0" +
            "4o00f00v00v00v00v00100Z00p00Z00v00f00f00f00n02I00f09D00Y09S00Z00f04g03I00g00n00w00X00n00f00f00n00v00f00f00n00v" +
            "00g00v00n04Y00v00w00g00g00n00X00X00v00v00o00o00n00o00n00v00v00X04o00v00X02Q00X00X04g00n04Y00v00X00X00w00w00X00" +
            "n00n00Z00Y00v00f00f00f00f00Y00n00g00f00Y00v00v00Y00o04Y00v00o00g00o00v00X0I302200n00X02300w0GZ00n00f00f00Y0I30" +
            "0f00Y00n00f02Q00n00Y00X00v00f04g00n00v00w00w00v02300Y02300g00Z00o00v00v00f04h00w00x00n02I02I00Y00f00n00w00w00X" +
            "02300n00v00v00v00Y00g00v00n04w04w00g02B02C00w00f00Y00o00n00f00n00Y00g00n02B02J02202I02I09C00w02B02Q02B02B02J02" +
            "Q09C00g00Z00h00Z00v00o00w00w00Y00X00n00v00n00n00X00g00o00v00n00f00v00g00v00v00h00g00v00v00X00Y00v00v00o00v00X0" +
            "0g02w00X00n00n00X00Y02B00f00Y00Y00w00f00n00Y00g00n02C02K02Y02o00n00Y00v00f00X00v00v00h00Z00X03202A00x00a00Y00f" +
            "00f02B09D00n09J00Y09T0Gp09C09J09C09J0Gh09S0250Gh00g00o02Q00w02J00w09C0Gx09L09500w02A02Q02Q02K08J02A00Y0IC00v04" +
            "h02Q02J02Q02I02I04o02A00Y00v00g0DB00v0D300o0AZ00v00n00g00Y0Gh00o00o00g00h00a04Y02K02402Y02B02J00g00f0Gh00o00Y0" +
            "0h00Y00o00n00f02300i00q09C09K02400x00Y00v00v00Y00w00p00h00p02400Y00o09400Y00Y00o0XD0Gp0GZ03B02Q00g00o00w00h00Y" +
            "00p00X00Y02300v00v00g00o00Y02400Z00Z00p0230CB00X00n00Y00g00n00Y00o00o00w00o00g08C08K00x00x00g02300h00a00w00Y00" +
            "h00g00w00p00h00Z00p00w00Y00h00g00h00p00g00v00o00n00o00g00o00a09B09J00f00v00o00o00v00g03A02w0X600X00n00v00g00v0" +
            "0n00v00v00Y00g00f04Z04p00n00Y00Y00v00o00v00f00n04w00f00Y00g00w00Z00g00n00n00v00h00w00v00v00v00o00g00Y00o00n00n" +
            "00X00f00n00X00v00v00g00o00f00g00Y00n04Z04w04w00n00g00o00Y00v04o04o00Y00v00v00n00g04g00f00w00n00v00X00w00v00g00" +
            "v00n00v03300P00f00n00f02300f02I00Y00v00f00v00Y00v00X00X00f04g00f00n00n00X00n00Y00v00v04Y1Gb00n04w00f00g00o00g0" +
            "0g00f00n00Y00o00n00f00n00f00n00Y00o00g00n00Y00Y00w02B00g00n00v00o00w00n02A02Q00w00o00v00g00g00f00Y00h00h00v00n" +
            "00g00n00n00w00n00v00v00Y00o04w00g04w00v04w04w00n00n02o00Y00v00w00v00v00n00w00X00v00g00v00v00Y00o00v00g00g00f00" +
            "v0Wy03B00w04w0DB00X04Y0GZ00n00n00X00X00X00f00n00Y00v0GZ00v00n00X00Y00v00Y00X00n00f00f00Y00f00f00n02Q00v00n00o0" +
            "0Y02300v00f00n00X00f"
    )

    private val packedAll: String by lazy {
        buildString(19500) {
            for (chunk in PACKED_CHUNKS) append(chunk)
        }
    }

    private val index: Map<String, Int> by lazy {
        HashMap<String, Int>(8666).apply {
            var i = 0
            for (chunk in WORD_CHUNKS) {
                var start = 0
                while (start <= chunk.length) {
                    val sep = chunk.indexOf('|', start)
                    val end = if (sep < 0) chunk.length else sep
                    if (end > start) {
                        put(chunk.substring(start, end), i++)
                    }
                    if (sep < 0) break
                    start = sep + 1
                }
            }
        }
    }

    fun contains(cleanWord: String): Boolean = index.containsKey(cleanWord)

    /** 音节数 `1..7`；未命中返回 null。 */
    fun syllableCount(cleanWord: String): Int? = rawOf(cleanWord)?.let { it and 0b111 }

    /** 词尾收势类 `0..3`；未命中返回 null。 */
    fun codaClass(cleanWord: String): Int? = rawOf(cleanWord)?.let { (it shr 3) and 0b11 }

    /** 前 6 个音节的重读等级数组（`0=非重读, 1=主重读, 2=次重读`）；未命中返回 null。 */
    fun stressPattern(cleanWord: String): IntArray? {
        val raw = rawOf(cleanWord) ?: return null
        val n = raw and 0b111
        val capped = minOf(n, 6)
        return IntArray(capped) { idx -> (raw shr (5 + idx * 2)) and 0b11 }
    }

    private fun rawOf(cleanWord: String): Int? {
        val i = index[cleanWord] ?: return null
        val p = packedAll
        val offset = i * 3
        if (offset + 2 >= p.length) return null
        val v0 = ALPHABET.indexOf(p[offset])
        val v1 = ALPHABET.indexOf(p[offset + 1])
        val v2 = ALPHABET.indexOf(p[offset + 2])
        if (v0 < 0 || v1 < 0 || v2 < 0) return null
        return (v0 shl 12) or (v1 shl 6) or v2
    }
}
